package com.accessflow.dashboard;

import com.accessflow.grant.PermissionLevel;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dashboard numbers are computed by the database from real rows, scoped by the caller's role. */
class DashboardIT extends AbstractIntegrationTest {

    @Test
    void approverSummaryCountsOnlyTheirResources() throws Exception {
        User owner = data.user(Role.APPROVER);
        ProtectedResource first = data.resource(owner);
        ProtectedResource second = data.resource(owner);
        ProtectedResource notMine = data.resource(data.user(Role.APPROVER));
        Instant now = Instant.now();
        data.grant(data.user(Role.EMPLOYEE), first, PermissionLevel.READ, now.minusSeconds(60), null);
        data.grant(data.user(Role.EMPLOYEE), first, PermissionLevel.READ, now.minusSeconds(60), now.plus(Duration.ofDays(3)));
        data.grant(data.user(Role.EMPLOYEE), second, PermissionLevel.WRITE, now.minusSeconds(60), now.plus(Duration.ofDays(30)));
        data.grant(data.user(Role.EMPLOYEE), notMine, PermissionLevel.READ, now.minusSeconds(60), null);
        data.pendingRequest(data.user(Role.EMPLOYEE), second, PermissionLevel.READ, null);

        mvc.perform(authGet("/api/v1/dashboard/summary", data.token(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("OWNED_RESOURCES"))
                .andExpect(jsonPath("$.activeGrants").value(3))
                .andExpect(jsonPath("$.pendingRequests").value(1))
                .andExpect(jsonPath("$.expiringSoon").value(1))
                .andExpect(jsonPath("$.resources").value(2));
    }

    @Test
    void decisionStatisticsAndTrendsReflectApprovalsAndRejections() throws Exception {
        User owner = data.user(Role.APPROVER);
        String ownerToken = data.token(owner);
        ProtectedResource resource = data.resource(owner);
        for (int i = 0; i < 3; i++) {
            var request = data.pendingRequest(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, null);
            String action = i < 2 ? "approve" : "reject";
            mvc.perform(authPost("/api/v1/access-requests/" + request.getId() + "/" + action, ownerToken,
                    "{\"comment\":\"decision " + i + "\"}")).andExpect(status().isOk());
        }

        mvc.perform(authGet("/api/v1/dashboard/summary", ownerToken))
                .andExpect(jsonPath("$.approvedLast30Days").value(2))
                .andExpect(jsonPath("$.rejectedLast30Days").value(1))
                .andExpect(jsonPath("$.approvalRate").value(66.7))
                .andExpect(jsonPath("$.medianDecisionHours").isNumber());

        String today = LocalDate.now(ZoneOffset.UTC).toString();
        mvc.perform(authGet("/api/v1/dashboard/trends?days=7", ownerToken))
                .andExpect(jsonPath("$.points", hasSize(7)))
                .andExpect(jsonPath("$.points[6].date").value(today))
                .andExpect(jsonPath("$.points[6].submitted").value(3))
                .andExpect(jsonPath("$.points[6].approved").value(2))
                .andExpect(jsonPath("$.points[6].rejected").value(1));
    }

    @Test
    void employeeSeesOnlyPersonalNumbersAndActivity() throws Exception {
        User employee = data.user(Role.EMPLOYEE);
        ProtectedResource resource = data.resource(data.user(Role.APPROVER));
        data.grant(employee, resource, PermissionLevel.READ, Instant.now().minusSeconds(60), null);
        mvc.perform(authPost("/api/v1/access-requests", data.token(employee), """
                        {"resourceId":"%s","permissionLevel":"WRITE","justification":"Upgrade needed for the Q3 data migration."}"""
                        .formatted(resource.getId())))
                .andExpect(status().isCreated());

        mvc.perform(authGet("/api/v1/dashboard/summary", data.token(employee)))
                .andExpect(jsonPath("$.scope").value("PERSONAL"))
                .andExpect(jsonPath("$.activeGrants").value(1))
                .andExpect(jsonPath("$.pendingRequests").value(1));
        mvc.perform(authGet("/api/v1/dashboard/activity?limit=5", data.token(employee)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].action").value("REQUEST_SUBMITTED"))
                .andExpect(jsonPath("$[0].category").value("ACCESS_REQUEST"));
    }

    @Test
    void utilizationRanksResourcesByActiveGrants() throws Exception {
        User owner = data.user(Role.APPROVER);
        ProtectedResource busy = data.resource(owner);
        ProtectedResource quiet = data.resource(owner);
        for (int i = 0; i < 3; i++) {
            data.grant(data.user(Role.EMPLOYEE), busy, PermissionLevel.READ, Instant.now().minusSeconds(60), null);
        }
        data.grant(data.user(Role.EMPLOYEE), quiet, PermissionLevel.READ, Instant.now().minusSeconds(60), null);

        mvc.perform(authGet("/api/v1/dashboard/utilization?limit=5", data.token(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.topResources[0].name").value(busy.getName()))
                .andExpect(jsonPath("$.topResources[0].activeGrants").value(3))
                .andExpect(jsonPath("$.topResources[1].activeGrants").value(1))
                .andExpect(jsonPath("$.byType[0].type").value("APPLICATION"))
                .andExpect(jsonPath("$.byType[0].activeGrants").value(4));
    }

    @Test
    void trendWindowIsValidated() throws Exception {
        mvc.perform(authGet("/api/v1/dashboard/trends?days=1000", data.token(data.user(Role.ADMIN))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
