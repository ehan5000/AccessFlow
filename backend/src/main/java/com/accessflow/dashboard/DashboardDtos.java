package com.accessflow.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class DashboardDtos {

    private DashboardDtos() {
    }

    public enum Scope {
        /** Administrators: the whole organization. */
        ORGANIZATION,
        /** Approvers: the resources they own. */
        OWNED_RESOURCES,
        /** Employees: their own requests and grants. */
        PERSONAL
    }

    /**
     * @param medianDecisionHours median time from submission to decision over the window; null when no decisions
     */
    public record Summary(
            Scope scope,
            long activeGrants,
            long pendingRequests,
            long expiringSoon,
            long resources,
            long approvedLast30Days,
            long rejectedLast30Days,
            Double approvalRate,
            Double medianDecisionHours) {
    }

    public record TrendPoint(LocalDate date, long submitted, long approved, long rejected) {
    }

    public record Trends(Scope scope, int days, List<TrendPoint> points) {
    }

    public record ResourceUsage(UUID resourceId, String name, String type, String sensitivity, long activeGrants,
                                long pendingRequests) {
    }

    public record TypeUsage(String type, long activeGrants) {
    }

    public record Utilization(Scope scope, List<ResourceUsage> topResources, List<TypeUsage> byType) {
    }

    public record ActivityItem(Long id, Instant occurredAt, String actorEmail, String action, String category,
                               String outcome, String summary) {
    }
}
