package com.accessflow.dashboard;

import com.accessflow.dashboard.DashboardDtos.ActivityItem;
import com.accessflow.dashboard.DashboardDtos.Scope;
import com.accessflow.dashboard.DashboardDtos.Summary;
import com.accessflow.dashboard.DashboardDtos.Trends;
import com.accessflow.dashboard.DashboardDtos.Utilization;
import com.accessflow.security.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

@Service
public class DashboardService {

    static final Duration EXPIRING_WINDOW = Duration.ofDays(7);
    static final Duration DECISION_WINDOW = Duration.ofDays(30);

    private final DashboardQueries queries;
    private final Clock clock;

    public DashboardService(DashboardQueries queries, Clock clock) {
        this.queries = queries;
        this.clock = clock;
    }

    static Scope scopeFor(AuthenticatedUser user) {
        return switch (user.role()) {
            case ADMIN -> Scope.ORGANIZATION;
            case APPROVER -> Scope.OWNED_RESOURCES;
            case EMPLOYEE -> Scope.PERSONAL;
        };
    }

    @Transactional(readOnly = true)
    public Summary summary(AuthenticatedUser user) {
        Scope scope = scopeFor(user);
        Instant now = clock.instant();
        Map<String, Object> row = queries.summary(scope, user.id(), now, now.plus(EXPIRING_WINDOW), now.minus(DECISION_WINDOW));
        long approved = number(row.get("approved"));
        long rejected = number(row.get("rejected"));
        Double approvalRate = approved + rejected == 0 ? null : round(approved * 100.0 / (approved + rejected));
        Object median = row.get("median_hours");
        return new Summary(scope, number(row.get("active_grants")), number(row.get("pending_requests")),
                number(row.get("expiring_soon")), number(row.get("resources")), approved, rejected, approvalRate,
                median == null ? null : round(((Number) median).doubleValue()));
    }

    @Transactional(readOnly = true)
    public Trends trends(AuthenticatedUser user, int days) {
        Scope scope = scopeFor(user);
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate first = today.minusDays(days - 1L);
        return new Trends(scope, days, queries.trends(scope, user.id(), first, today));
    }

    @Transactional(readOnly = true)
    public Utilization utilization(AuthenticatedUser user, int limit) {
        Scope scope = scopeFor(user);
        return new Utilization(scope, queries.topResources(scope, user.id(), limit), queries.usageByType(scope, user.id()));
    }

    @Transactional(readOnly = true)
    public List<ActivityItem> recentActivity(AuthenticatedUser user, int limit) {
        return queries.recentActivity(scopeFor(user), user.id(), limit);
    }

    private static long number(Object value) {
        return value == null ? 0 : ((Number) value).longValue();
    }

    private static double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
