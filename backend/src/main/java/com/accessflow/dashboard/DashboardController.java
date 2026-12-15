package com.accessflow.dashboard;

import com.accessflow.dashboard.DashboardDtos.ActivityItem;
import com.accessflow.dashboard.DashboardDtos.Summary;
import com.accessflow.dashboard.DashboardDtos.Trends;
import com.accessflow.dashboard.DashboardDtos.Utilization;
import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Role-scoped analytics. The same endpoints serve every role; the server decides the scope
 * (organization, owned resources or personal) from the token, never from a client parameter.
 */
@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboard", description = "Role-scoped access analytics")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/summary")
    @Operation(summary = "Headline metrics: active grants, pending requests, expiring grants, decision stats")
    public Summary summary(AuthenticatedUser user) {
        return dashboardService.summary(user);
    }

    @GetMapping("/trends")
    @Operation(summary = "Daily submitted / approved / rejected counts")
    public Trends trends(AuthenticatedUser user, @RequestParam(defaultValue = "30") @Min(7) @Max(90) int days) {
        return dashboardService.trends(user, days);
    }

    @GetMapping("/utilization")
    @PreAuthorize("hasRole('APPROVER')")
    @Operation(summary = "Most-granted resources and active grants by resource type (approvers and administrators)")
    public Utilization utilization(AuthenticatedUser user, @RequestParam(defaultValue = "8") @Min(1) @Max(25) int limit) {
        return dashboardService.utilization(user, limit);
    }

    @GetMapping("/activity")
    @Operation(summary = "Recent security activity visible to the caller")
    public List<ActivityItem> activity(AuthenticatedUser user, @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
        return dashboardService.recentActivity(user, limit);
    }
}
