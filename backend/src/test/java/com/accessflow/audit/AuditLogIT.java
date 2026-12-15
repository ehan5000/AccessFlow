package com.accessflow.audit;

import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuditLogIT extends AbstractIntegrationTest {

    @Autowired
    private AuditService auditService;
    @Autowired
    private JdbcTemplate jdbc;

    private User admin;
    private String adminToken;
    private Long eventId;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.ADMIN);
        adminToken = data.token(admin);
        eventId = auditService.recordIndependently(AuditEntry.of(AuditAction.RESOURCE_UPDATED)
                .actor(admin.getId(), admin.getEmail()).entity("Resource", "r-1")
                .summary("IT marker " + admin.getEmail())
                .before(java.util.Map.of("sensitivity", "LOW"))
                .after(java.util.Map.of("sensitivity", "HIGH"))).getId();
    }

    @Test
    void databaseRefusesToUpdateAuditRecords() {
        assertThatThrownBy(() -> jdbc.update("update audit_event set summary = 'tampered' where id = ?", eventId))
                .isInstanceOf(DataAccessException.class)
                .rootCause().hasMessageContaining("append-only: UPDATE is not permitted");
        assertThat(jdbc.queryForObject("select summary from audit_event where id = ?", String.class, eventId))
                .startsWith("IT marker");
    }

    @Test
    void databaseRefusesToDeleteOrTruncateAuditRecords() {
        assertThatThrownBy(() -> jdbc.update("delete from audit_event where id = ?", eventId))
                .rootCause().hasMessageContaining("append-only: DELETE is not permitted");
        assertThatThrownBy(() -> jdbc.execute("truncate audit_event"))
                .rootCause().hasMessageContaining("append-only: TRUNCATE is not permitted");
        assertThat(jdbc.queryForObject("select count(*) from audit_event where id = ?", Integer.class, eventId)).isEqualTo(1);
    }

    @Test
    void apiExposesNoWayToModifyAuditRecords() throws Exception {
        int putStatus = mvc.perform(put("/api/v1/audit-events/" + eventId).header("Authorization", "Bearer " + adminToken)
                .contentType("application/json").content("{}")).andReturn().getResponse().getStatus();
        int deleteStatus = mvc.perform(delete("/api/v1/audit-events/" + eventId).header("Authorization", "Bearer " + adminToken))
                .andReturn().getResponse().getStatus();

        assertThat(putStatus).isIn(404, 405);
        assertThat(deleteStatus).isIn(404, 405);
    }

    @Test
    void beforeAndAfterStateIsStoredAsJsonAndSearchable() throws Exception {
        mvc.perform(authGet("/api/v1/audit-events?search=" + admin.getEmail() + "&action=RESOURCE_UPDATED", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].category").value("RESOURCE"))
                .andExpect(jsonPath("$.content[0].beforeState").value("{\"sensitivity\": \"LOW\"}"))
                .andExpect(jsonPath("$.content[0].afterState").value("{\"sensitivity\": \"HIGH\"}"));
        String jsonType = jdbc.queryForObject("select jsonb_typeof(after_state) from audit_event where id = ?", String.class, eventId);
        assertThat(jsonType).isEqualTo("object");
    }

    @Test
    void categoryAndOutcomeFiltersApply() throws Exception {
        mvc.perform(authGet("/api/v1/audit-events?category=RESOURCE&outcome=FAILURE&search=" + admin.getEmail(), adminToken))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(authGet("/api/v1/audit-events?category=RESOURCE&outcome=SUCCESS&search=" + admin.getEmail(), adminToken))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void exportingTheLogIsItselfAudited() throws Exception {
        MvcResult csv = mvc.perform(authGet("/api/v1/audit-events/export?search=" + admin.getEmail(), adminToken))
                .andExpect(status().isOk()).andReturn();

        assertThat(csv.getResponse().getContentAsString()).startsWith("id,occurred_at,actor").contains("IT marker");
        Integer exports = jdbc.queryForObject(
                "select count(*) from audit_event where action = 'AUDIT_LOG_EXPORTED' and actor_id = ?", Integer.class, admin.getId());
        assertThat(exports).isEqualTo(1);
    }

    @Test
    void sortingOnUnlistedFieldsIsRejected() throws Exception {
        mvc.perform(authGet("/api/v1/audit-events?sort=ipAddress,asc", adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}
