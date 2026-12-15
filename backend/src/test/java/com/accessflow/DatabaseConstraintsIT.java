package com.accessflow;

import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequest;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The schema enforces the core invariants on its own: these statements bypass the application
 * entirely (as a buggy deployment or a manual SQL session would) and must still be refused.
 */
class DatabaseConstraintsIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private void insertGrant(UUID user, UUID resource, String status) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("""
                insert into access_grant (id, user_id, resource_id, permission_level, status, granted_by_id, granted_at,
                                          ended_at, created_at, updated_at)
                values (?, ?, ?, 'READ', ?, ?, ?, ?, ?, ?)""",
                UUID.randomUUID(), user, resource, status, user, now, status.equals("ACTIVE") ? null : now, now, now);
    }

    @Test
    void secondActiveGrantForTheSameUserAndResourceIsImpossible() {
        User user = data.user(Role.EMPLOYEE);
        ProtectedResource resource = data.resource(data.user(Role.APPROVER));
        insertGrant(user.getId(), resource.getId(), "ACTIVE");

        assertThatThrownBy(() -> insertGrant(user.getId(), resource.getId(), "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ux_access_grant_one_active");
        // historical (ended) grants for the same pair are fine
        insertGrant(user.getId(), resource.getId(), "REVOKED");
    }

    @Test
    void secondPendingRequestIsImpossible() {
        User user = data.user(Role.EMPLOYEE);
        ProtectedResource resource = data.resource(data.user(Role.APPROVER));
        data.pendingRequest(user, resource, PermissionLevel.READ, null);

        assertThatThrownBy(() -> data.pendingRequest(user, resource, PermissionLevel.WRITE, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ux_access_request_one_pending");
    }

    @Test
    void selfReviewIsRejectedByTheDatabase() {
        User user = data.user(Role.APPROVER);
        AccessRequest request = data.pendingRequest(user, data.resource(data.user(Role.APPROVER)), PermissionLevel.READ, null);

        assertThatThrownBy(() -> jdbc.update(
                "update access_request set status = 'APPROVED', reviewer_id = requester_id, decided_at = now() where id = ?",
                request.getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_request_no_self_review");
    }

    @Test
    void decisionColumnsMustMatchTheStatus() {
        AccessRequest request = data.pendingRequest(data.user(Role.EMPLOYEE), data.resource(data.user(Role.APPROVER)),
                PermissionLevel.READ, null);

        assertThatThrownBy(() -> jdbc.update("update access_request set status = 'APPROVED' where id = ?", request.getId()))
                .hasMessageContaining("ck_request_decision_consistency");
    }

    @Test
    void sensitiveResourcesMustBeTimeBoundAtTheSchemaLevel() {
        User owner = data.user(Role.APPROVER);
        Timestamp now = Timestamp.from(Instant.now());

        assertThatThrownBy(() -> jdbc.update("""
                insert into protected_resource (id, name, type, description, sensitivity, owner_id, max_grant_days, created_at, updated_at)
                values (?, ?, 'DATABASE', 'x', 'CRITICAL', ?, null, ?, ?)""", UUID.randomUUID(), "raw-" + UUID.randomUUID(),
                owner.getId(), now, now))
                .hasMessageContaining("ck_resource_sensitive_is_time_bound");
    }

    @Test
    void justificationMustBeMeaningful() {
        AccessRequest request = data.pendingRequest(data.user(Role.EMPLOYEE), data.resource(data.user(Role.APPROVER)),
                PermissionLevel.READ, null);

        assertThatThrownBy(() -> jdbc.update("update access_request set justification = '   short    ' where id = ?", request.getId()))
                .hasMessageContaining("ck_request_justification_length");
    }

    @Test
    void emailsAreStoredLowercaseAndUnique() {
        User user = data.user(Role.EMPLOYEE);
        assertThat(user.getEmail()).isEqualTo(user.getEmail().toLowerCase());

        assertThatThrownBy(() -> jdbc.update("update app_user set email = upper(email) where id = ?", user.getId()))
                .hasMessageContaining("ck_app_user_email_lowercase");
    }

    @Test
    void flywayAppliedTheVersionedSchema() {
        Integer applied = jdbc.queryForObject("select count(*) from flyway_schema_history where success", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(1);
    }
}
