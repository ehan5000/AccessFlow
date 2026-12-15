package com.accessflow.request;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEventRepository;
import com.accessflow.audit.AuditEventResponse;
import com.accessflow.audit.AuditQuery;
import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.AccessGrantRepository;
import com.accessflow.grant.GrantStatus;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The request lifecycle end to end over HTTP, including the audit trail each step leaves. */
class AccessWorkflowIT extends AbstractIntegrationTest {

    @Autowired
    private AccessGrantRepository grants;
    @Autowired
    private AccessRequestRepository requests;
    @Autowired
    private AuditEventRepository auditEvents;

    private User employee;
    private User owner;
    private String employeeToken;
    private String ownerToken;

    @BeforeEach
    void setUp() {
        employee = data.user(Role.EMPLOYEE);
        owner = data.user(Role.APPROVER);
        employeeToken = data.token(employee);
        ownerToken = data.token(owner);
    }

    private String submit(ProtectedResource resource, String level, Integer days) throws Exception {
        MvcResult result = mvc.perform(authPost("/api/v1/access-requests", employeeToken, """
                        {"resourceId":"%s","permissionLevel":"%s","durationDays":%s,
                         "justification":"Need this for incident INC-7781 root-cause analysis."}"""
                        .formatted(resource.getId(), level, days)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        return json(result, "$.id");
    }

    private List<AuditAction> auditTrailFor(ProtectedResource resource) {
        return auditEvents.findAll(new AuditQuery(null, null, null, null, resource.getId(), null, null, null).toSpecification(),
                        PageRequest.of(0, 50, Sort.by("occurredAt", "id")))
                .map(AuditEventResponse::from).map(AuditEventResponse::action).getContent();
    }

    @Test
    void submitApproveUseAndRevoke() throws Exception {
        ProtectedResource resource = data.resource(owner, Sensitivity.HIGH, 30);
        String requestId = submit(resource, "WRITE", 14);

        // the owner sees it in their review queue with the actions they may take
        mvc.perform(authGet("/api/v1/access-requests?scope=REVIEW&status=PENDING&resourceId=" + resource.getId(), ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(requestId))
                .andExpect(jsonPath("$.content[0].allowedActions.approve").value(true));

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", ownerToken,
                        "{\"comment\":\"Approved for the incident\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reviewer.id").value(owner.getId().toString()));

        AccessGrant grant = grants.findActive(employee.getId(), resource.getId()).orElseThrow();
        assertThat(grant.getPermissionLevel()).isEqualTo(PermissionLevel.WRITE);
        assertThat(grant.getSourceRequestId()).isEqualTo(UUID.fromString(requestId));
        assertThat(grant.getExpiresAt()).isCloseTo(Instant.now().plus(Duration.ofDays(14)), within(Duration.ofMinutes(1)));

        // the catalog now reflects the employee's access
        mvc.perform(authGet("/api/v1/catalog?search=" + resource.getName(), employeeToken))
                .andExpect(jsonPath("$.content[0].myGrant.permissionLevel").value("WRITE"))
                .andExpect(jsonPath("$.content[0].myPendingRequest").doesNotExist());

        mvc.perform(authPost("/api/v1/grants/" + grant.getId() + "/revoke", ownerToken, "{\"reason\":\"Incident closed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.endReason").value("Incident closed"));

        assertThat(grants.findActive(employee.getId(), resource.getId())).isEmpty();
        assertThat(auditTrailFor(resource)).containsExactly(AuditAction.REQUEST_SUBMITTED, AuditAction.GRANT_CREATED,
                AuditAction.REQUEST_APPROVED, AuditAction.GRANT_REVOKED);
    }

    @Test
    void approvingAnUpgradeSupersedesTheLowerGrant() throws Exception {
        ProtectedResource resource = data.resource(owner);
        AccessGrant read = data.grant(employee, resource, PermissionLevel.READ, Instant.now().minusSeconds(3600), null);
        String requestId = submit(resource, "ADMIN", null);

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", ownerToken, "{}"))
                .andExpect(status().isOk());

        assertThat(grants.findById(read.getId()).orElseThrow().getStatus()).isEqualTo(GrantStatus.SUPERSEDED);
        assertThat(grants.findActive(employee.getId(), resource.getId()).orElseThrow().getPermissionLevel())
                .isEqualTo(PermissionLevel.ADMIN);
    }

    @Test
    void requestingAccessYouAlreadyHaveIsRejected() throws Exception {
        ProtectedResource resource = data.resource(owner);
        data.grant(employee, resource, PermissionLevel.WRITE, Instant.now().minusSeconds(60), null);

        mvc.perform(authPost("/api/v1/access-requests", employeeToken, """
                        {"resourceId":"%s","permissionLevel":"READ","justification":"Need read access for the quarterly report."}"""
                        .formatted(resource.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_GRANT"));
    }

    @Test
    void secondPendingRequestForTheSameResourceIsRejected() throws Exception {
        ProtectedResource resource = data.resource(owner);
        submit(resource, "READ", null);

        mvc.perform(authPost("/api/v1/access-requests", employeeToken, """
                        {"resourceId":"%s","permissionLevel":"WRITE","justification":"Need write access for the quarterly report."}"""
                        .formatted(resource.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PENDING_REQUEST"));
    }

    @Test
    void decidedRequestCannotBeDecidedAgain() throws Exception {
        ProtectedResource resource = data.resource(owner);
        String requestId = submit(resource, "READ", null);
        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/reject", ownerToken,
                "{\"comment\":\"Use the shared analytics role\"}")).andExpect(status().isOk());

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", ownerToken, "{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));
        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/cancel", employeeToken, ""))
                .andExpect(status().isConflict());
        assertThat(grants.findActive(employee.getId(), resource.getId())).isEmpty();
    }

    @Test
    void approverCannotDecideRequestsForResourcesTheyDoNotOwn() throws Exception {
        ProtectedResource resource = data.resource(owner);
        String requestId = submit(resource, "READ", null);
        String otherApprover = data.token(data.user(Role.APPROVER));

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", otherApprover, "{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_RESOURCE_APPROVER"));
        // and cannot even see it
        mvc.perform(authGet("/api/v1/access-requests/" + requestId, otherApprover)).andExpect(status().isNotFound());
        assertThat(requests.findById(UUID.fromString(requestId)).orElseThrow().getStatus()).isEqualTo(AccessRequestStatus.PENDING);
    }

    @Test
    void ownerWhoRequestsTheirOwnResourceNeedsAnotherReviewer() throws Exception {
        ProtectedResource resource = data.resource(owner);
        MvcResult created = mvc.perform(authPost("/api/v1/access-requests", ownerToken, """
                        {"resourceId":"%s","permissionLevel":"ADMIN","justification":"Need admin rights to rotate the service keys."}"""
                        .formatted(resource.getId())))
                .andExpect(status().isCreated()).andReturn();
        String requestId = json(created, "$.id");

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", ownerToken, "{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SELF_APPROVAL_FORBIDDEN"));
        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", data.token(data.user(Role.ADMIN)), "{}"))
                .andExpect(status().isOk());
    }

    @Test
    void staleVersionFromTheUiIsRejected() throws Exception {
        ProtectedResource resource = data.resource(owner);
        String requestId = submit(resource, "READ", null);

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/approve", ownerToken, "{\"version\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void timeBoundPolicyIsEnforcedForSensitiveResources() throws Exception {
        ProtectedResource critical = data.resource(owner, Sensitivity.CRITICAL, 7);

        mvc.perform(authPost("/api/v1/access-requests", employeeToken, """
                        {"resourceId":"%s","permissionLevel":"READ","durationDays":30,
                         "justification":"Need production access for the incident bridge."}""".formatted(critical.getId())))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("POLICY_VIOLATION"));
    }

    @Test
    void requesterCanCancelAndTheCatalogUpdates() throws Exception {
        ProtectedResource resource = data.resource(owner);
        String requestId = submit(resource, "READ", null);
        mvc.perform(authGet("/api/v1/catalog?search=" + resource.getName(), employeeToken))
                .andExpect(jsonPath("$.content[0].myPendingRequest.id").value(requestId));

        mvc.perform(authPost("/api/v1/access-requests/" + requestId + "/cancel?version=0", employeeToken, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(authGet("/api/v1/catalog?search=" + resource.getName(), employeeToken))
                .andExpect(jsonPath("$.content[0].myPendingRequest").doesNotExist());
    }

    @Test
    void archivingAResourceRevokesGrantsAndCancelsPendingRequestsAtomically() throws Exception {
        ProtectedResource resource = data.resource(owner);
        User holder = data.user(Role.EMPLOYEE);
        AccessGrant grant = data.grant(holder, resource, PermissionLevel.READ, Instant.now().minusSeconds(60), null);
        String requestId = submit(resource, "WRITE", null);
        String adminToken = data.token(data.user(Role.ADMIN));

        mvc.perform(authPost("/api/v1/resources/" + resource.getId() + "/archive", adminToken, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true));

        assertThat(grants.findById(grant.getId()).orElseThrow().getStatus()).isEqualTo(GrantStatus.REVOKED);
        assertThat(requests.findById(UUID.fromString(requestId)).orElseThrow().getStatus()).isEqualTo(AccessRequestStatus.CANCELLED);
        mvc.perform(authPost("/api/v1/access-requests", employeeToken, """
                        {"resourceId":"%s","permissionLevel":"READ","justification":"Need read access for the quarterly report."}"""
                        .formatted(resource.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_ARCHIVED"));
    }

    @Test
    void employeesSeeOnlyTheirOwnGrantsAndApproversOnlyTheirResources() throws Exception {
        ProtectedResource mine = data.resource(owner);
        ProtectedResource someoneElses = data.resource(data.user(Role.APPROVER));
        data.grant(employee, mine, PermissionLevel.READ, Instant.now().minusSeconds(60), null);
        data.grant(employee, someoneElses, PermissionLevel.READ, Instant.now().minusSeconds(60), null);
        data.grant(data.user(Role.EMPLOYEE), mine, PermissionLevel.READ, Instant.now().minusSeconds(60), null);

        mvc.perform(authGet("/api/v1/grants?status=ACTIVE", employeeToken))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(authGet("/api/v1/grants?status=ACTIVE", ownerToken))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].resource.id").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.equalTo(mine.getId().toString()))));
    }

    @Test
    void csvExportIsScopedAndNeutralizesFormulas() throws Exception {
        ProtectedResource resource = data.resource(owner);
        mvc.perform(authPost("/api/v1/access-requests", employeeToken, """
                        {"resourceId":"%s","permissionLevel":"READ","justification":"=HYPERLINK(\\"http://evil.example\\") please approve"}"""
                        .formatted(resource.getId())))
                .andExpect(status().isCreated());

        MvcResult csv = mvc.perform(authGet("/api/v1/access-requests/export?scope=MINE", employeeToken))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(csv.getResponse().getContentType()).startsWith("text/csv");
        assertThat(csv.getResponse().getHeader("Content-Disposition")).contains("attachment", "accessflow-requests-");
        String body = csv.getResponse().getContentAsString();
        assertThat(body).startsWith("request_id,requester,email").contains("\"'=HYPERLINK(");
        assertThat(body.lines().count()).isEqualTo(2);
    }
}
