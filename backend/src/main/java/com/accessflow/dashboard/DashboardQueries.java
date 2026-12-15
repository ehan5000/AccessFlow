package com.accessflow.dashboard;

import com.accessflow.audit.AuditAction;
import com.accessflow.dashboard.DashboardDtos.ActivityItem;
import com.accessflow.dashboard.DashboardDtos.ResourceUsage;
import com.accessflow.dashboard.DashboardDtos.Scope;
import com.accessflow.dashboard.DashboardDtos.TrendPoint;
import com.accessflow.dashboard.DashboardDtos.TypeUsage;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Aggregation queries for the dashboard.
 *
 * <p>Analytics are a read model, so they use SQL directly instead of loading entities: grouping,
 * {@code FILTER}, {@code generate_series} and {@code percentile_cont} run inside PostgreSQL and
 * return a few rows. Scope predicates are fixed SQL fragments chosen by an enum (never built
 * from user input); every value is a bind parameter.
 */
@Repository
class DashboardQueries {

    private final NamedParameterJdbcTemplate jdbc;

    DashboardQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Restricts rows joined as {@code r} (protected_resource) plus the subject alias. */
    private static String grantScope(Scope scope) {
        return switch (scope) {
            case ORGANIZATION -> "true";
            case OWNED_RESOURCES -> "r.owner_id = :actorId";
            case PERSONAL -> "g.user_id = :actorId";
        };
    }

    private static String requestScope(Scope scope) {
        return switch (scope) {
            case ORGANIZATION -> "true";
            case OWNED_RESOURCES -> "r.owner_id = :actorId";
            case PERSONAL -> "ar.requester_id = :actorId";
        };
    }

    private static String resourceScope(Scope scope) {
        return scope == Scope.OWNED_RESOURCES ? "r.owner_id = :actorId" : "true";
    }

    Map<String, Object> summary(Scope scope, UUID actorId, Instant now, Instant expiringBefore, Instant since) {
        String g = grantScope(scope);
        String rq = requestScope(scope);
        String sql = """
                select
                  (select count(*) from access_grant g join protected_resource r on r.id = g.resource_id
                     where g.status = 'ACTIVE' and (g.expires_at is null or g.expires_at > :now) and %1$s) as active_grants,
                  (select count(*) from access_request ar join protected_resource r on r.id = ar.resource_id
                     where ar.status = 'PENDING' and %2$s) as pending_requests,
                  (select count(*) from access_grant g join protected_resource r on r.id = g.resource_id
                     where g.status = 'ACTIVE' and g.expires_at > :now and g.expires_at <= :expiringBefore and %1$s) as expiring_soon,
                  (select count(*) from protected_resource r where r.archived_at is null and %3$s) as resources,
                  (select count(*) from access_request ar join protected_resource r on r.id = ar.resource_id
                     where ar.status = 'APPROVED' and ar.decided_at >= :since and %2$s) as approved,
                  (select count(*) from access_request ar join protected_resource r on r.id = ar.resource_id
                     where ar.status = 'REJECTED' and ar.decided_at >= :since and %2$s) as rejected,
                  (select percentile_cont(0.5) within group (order by extract(epoch from (ar.decided_at - ar.created_at)) / 3600.0)
                     from access_request ar join protected_resource r on r.id = ar.resource_id
                     where ar.status in ('APPROVED', 'REJECTED') and ar.decided_at >= :since and %2$s) as median_hours
                """.formatted(g, rq, resourceScope(scope));
        return jdbc.queryForMap(sql, params(actorId)
                .addValue("now", utc(now))
                .addValue("expiringBefore", utc(expiringBefore))
                .addValue("since", utc(since)));
    }

    List<TrendPoint> trends(Scope scope, UUID actorId, LocalDate firstDay, LocalDate lastDay) {
        String rq = requestScope(scope);
        String sql = """
                with days as (
                  select cast(d as date) as day
                  from generate_series(cast(:firstDay as date), cast(:lastDay as date), interval '1 day') d
                ),
                submitted as (
                  select cast(ar.created_at at time zone 'UTC' as date) as day, count(*) as n
                  from access_request ar join protected_resource r on r.id = ar.resource_id
                  where ar.created_at >= :fromTs and %1$s
                  group by 1
                ),
                decided as (
                  select cast(ar.decided_at at time zone 'UTC' as date) as day,
                         count(*) filter (where ar.status = 'APPROVED') as approved,
                         count(*) filter (where ar.status = 'REJECTED') as rejected
                  from access_request ar join protected_resource r on r.id = ar.resource_id
                  where ar.decided_at >= :fromTs and ar.status in ('APPROVED', 'REJECTED') and %1$s
                  group by 1
                )
                select d.day, coalesce(s.n, 0) as submitted, coalesce(x.approved, 0) as approved,
                       coalesce(x.rejected, 0) as rejected
                from days d
                left join submitted s on s.day = d.day
                left join decided x on x.day = d.day
                order by d.day
                """.formatted(rq);
        return jdbc.query(sql, params(actorId)
                        .addValue("firstDay", firstDay)
                        .addValue("lastDay", lastDay)
                        .addValue("fromTs", firstDay.atStartOfDay().atOffset(ZoneOffset.UTC)),
                (rs, i) -> new TrendPoint(rs.getObject("day", LocalDate.class), rs.getLong("submitted"),
                        rs.getLong("approved"), rs.getLong("rejected")));
    }

    List<ResourceUsage> topResources(Scope scope, UUID actorId, int limit) {
        String sql = """
                select r.id, r.name, r.type, r.sensitivity,
                       count(g.id) as active_grants,
                       (select count(*) from access_request ar where ar.resource_id = r.id and ar.status = 'PENDING') as pending
                from protected_resource r
                left join access_grant g on g.resource_id = r.id and g.status = 'ACTIVE'
                where r.archived_at is null and %s
                group by r.id, r.name, r.type, r.sensitivity
                order by active_grants desc, pending desc, r.name
                limit :limit
                """.formatted(resourceScope(scope));
        return jdbc.query(sql, params(actorId).addValue("limit", limit),
                (rs, i) -> new ResourceUsage(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("type"),
                        rs.getString("sensitivity"), rs.getLong("active_grants"), rs.getLong("pending")));
    }

    List<TypeUsage> usageByType(Scope scope, UUID actorId) {
        String sql = """
                select r.type, count(g.id) as active_grants
                from protected_resource r
                join access_grant g on g.resource_id = r.id and g.status = 'ACTIVE'
                where %s
                group by r.type
                order by active_grants desc
                """.formatted(resourceScope(scope));
        return jdbc.query(sql, params(actorId), (rs, i) -> new TypeUsage(rs.getString("type"), rs.getLong("active_grants")));
    }

    List<ActivityItem> recentActivity(Scope scope, UUID actorId, int limit) {
        String predicate = switch (scope) {
            case ORGANIZATION -> "true";
            case OWNED_RESOURCES -> "(e.actor_id = :actorId or e.resource_id in (select id from protected_resource where owner_id = :actorId))";
            case PERSONAL -> """
                    (e.actor_id = :actorId
                     or (e.entity_type = 'AccessRequest' and e.entity_id in (select cast(id as varchar) from access_request where requester_id = :actorId))
                     or (e.entity_type = 'Grant' and e.entity_id in (select cast(id as varchar) from access_grant where user_id = :actorId)))""";
        };
        String sql = """
                select e.id, e.occurred_at, e.actor_email, e.action, e.outcome, e.summary
                from audit_event e
                where %s
                order by e.occurred_at desc, e.id desc
                limit :limit
                """.formatted(predicate);
        return jdbc.query(sql, params(actorId).addValue("limit", limit), DashboardQueries::activity);
    }

    private static ActivityItem activity(ResultSet rs, int row) throws SQLException {
        String action = rs.getString("action");
        String category = AuditAction.valueOf(action).category().name();
        return new ActivityItem(rs.getLong("id"), rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                rs.getString("actor_email"), action, category, rs.getString("outcome"), rs.getString("summary"));
    }

    private static MapSqlParameterSource params(UUID actorId) {
        return new MapSqlParameterSource("actorId", actorId);
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
