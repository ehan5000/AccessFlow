package com.accessflow.grant;

import com.accessflow.resource.ProtectedResource;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GrantExpirationIT extends AbstractIntegrationTest {

    @Autowired
    private GrantService grantService;
    @Autowired
    private AccessGrantRepository grants;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void expiryJobEndsLapsedGrantsAndRecordsASystemAuditEvent() {
        ProtectedResource resource = data.resource(data.user(Role.APPROVER));
        Instant past = Instant.now().minus(Duration.ofDays(3));
        AccessGrant lapsed = data.grant(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, past, past.plus(Duration.ofDays(1)));
        AccessGrant stillValid = data.grant(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, past, Instant.now().plus(Duration.ofDays(1)));
        AccessGrant permanent = data.grant(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, past, null);

        while (grantService.expireDueGrants(100) == 100) {
            // drain every due grant in the shared test database
        }

        assertThat(grants.findById(lapsed.getId()).orElseThrow().getStatus()).isEqualTo(GrantStatus.EXPIRED);
        assertThat(grants.findById(stillValid.getId()).orElseThrow().getStatus()).isEqualTo(GrantStatus.ACTIVE);
        assertThat(grants.findById(permanent.getId()).orElseThrow().getStatus()).isEqualTo(GrantStatus.ACTIVE);
        String actor = jdbc.queryForObject("select actor_email from audit_event where entity_id = ? and action = 'GRANT_EXPIRED'",
                String.class, lapsed.getId().toString());
        assertThat(actor).isEqualTo("system");
    }

    @Test
    void lapsedGrantIsIgnoredForAccessDecisionsEvenBeforeTheJobRuns() throws Exception {
        User employee = data.user(Role.EMPLOYEE);
        User owner = data.user(Role.APPROVER);
        ProtectedResource resource = data.resource(owner);
        Instant past = Instant.now().minus(Duration.ofDays(10));
        AccessGrant lapsed = data.grant(employee, resource, PermissionLevel.ADMIN, past, past.plus(Duration.ofDays(1)));

        assertThat(grantService.effectiveGrant(employee.getId(), resource.getId())).isEmpty();

        // re-requesting is allowed, and approval retires the lapsed row instead of reporting a duplicate
        var created = mvc.perform(authPost("/api/v1/access-requests", data.token(employee), """
                        {"resourceId":"%s","permissionLevel":"READ","justification":"Access lapsed; still needed for OPS-221."}"""
                        .formatted(resource.getId())))
                .andExpect(status().isCreated()).andReturn();
        String requestId = json(created, "$.id");
        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", data.token(owner), "{}"))
                .andExpect(status().isOk());

        assertThat(grants.findById(lapsed.getId()).orElseThrow().getStatus()).isEqualTo(GrantStatus.EXPIRED);
        assertThat(grants.findActive(employee.getId(), resource.getId()).orElseThrow().getPermissionLevel())
                .isEqualTo(PermissionLevel.READ);
    }

    @Test
    void expiringSoonFilterAndFlag() throws Exception {
        User owner = data.user(Role.APPROVER);
        ProtectedResource resource = data.resource(owner);
        Instant now = Instant.now();
        data.grant(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, now.minusSeconds(60), now.plus(Duration.ofDays(2)));
        data.grant(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, now.minusSeconds(60), now.plus(Duration.ofDays(20)));

        mvc.perform(authGet("/api/v1/grants?expiringWithinDays=7&resourceId=" + resource.getId(), data.token(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].expiringSoon").value(true));
    }
}
