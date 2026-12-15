package com.accessflow.request;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditOutcome;
import com.accessflow.audit.AuditService;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.GrantService;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequestDtos.DecisionRequest;
import com.accessflow.request.AccessRequestDtos.RequestQuery;
import com.accessflow.request.AccessRequestDtos.Scope;
import com.accessflow.request.AccessRequestDtos.SubmitRequest;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceService;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.activeGrant;
import static com.accessflow.support.TestEntities.pendingRequest;
import static com.accessflow.support.TestEntities.principal;
import static com.accessflow.support.TestEntities.resource;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessRequestServiceTest {

    private static final String JUSTIFICATION = "Investigating incident INC-4411 in the billing pipeline.";

    @Mock
    private AccessRequestRepository requests;
    @Mock
    private ResourceService resources;
    @Mock
    private GrantService grants;
    @Mock
    private UserRepository users;
    @Mock
    private AuditService audit;

    private AccessRequestService service;
    private User employee;
    private User owner;
    private ProtectedResource resource;

    @BeforeEach
    void setUp() {
        service = new AccessRequestService(requests, resources, grants, users, audit, Clock.fixed(NOW, ZoneOffset.UTC));
        employee = user(Role.EMPLOYEE);
        owner = user(Role.APPROVER);
        resource = resource(owner, Sensitivity.HIGH, 30);
    }

    private static ErrorCode codeOf(Throwable t) {
        return ((ApiException) t).code();
    }

    @Nested
    class Submit {

        @BeforeEach
        void resourceExists() {
            when(resources.find(resource.getId())).thenReturn(resource);
        }

        @Test
        void rejectsArchivedResource() {
            resource.archive(NOW);
            SubmitRequest command = new SubmitRequest(resource.getId(), PermissionLevel.READ, JUSTIFICATION, 7);

            assertThatThrownBy(() -> service.submit(command, principal(employee)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.RESOURCE_ARCHIVED));
            verify(requests, never()).saveAndFlush(any());
        }

        @Test
        void requiresDurationOnTimeBoundResource() {
            SubmitRequest command = new SubmitRequest(resource.getId(), PermissionLevel.READ, JUSTIFICATION, null);

            assertThatThrownBy(() -> service.submit(command, principal(employee)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.POLICY_VIOLATION))
                    .hasMessageContaining("at most 30 days");
        }

        @Test
        void rejectsDurationAboveResourceMaximum() {
            SubmitRequest command = new SubmitRequest(resource.getId(), PermissionLevel.READ, JUSTIFICATION, 31);

            assertThatThrownBy(() -> service.submit(command, principal(employee)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.POLICY_VIOLATION));
        }

        @Test
        void rejectsRequestAlreadyCoveredByAnActiveGrant() {
            AccessGrant write = activeGrant(employee, resource, PermissionLevel.WRITE, null);
            when(grants.effectiveGrant(employee.getId(), resource.getId())).thenReturn(Optional.of(write));
            SubmitRequest command = new SubmitRequest(resource.getId(), PermissionLevel.READ, JUSTIFICATION, 7);

            assertThatThrownBy(() -> service.submit(command, principal(employee)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.DUPLICATE_GRANT));
        }

        @Test
        void allowsUpgradeFromALowerGrant() {
            AccessGrant read = activeGrant(employee, resource, PermissionLevel.READ, null);
            when(grants.effectiveGrant(employee.getId(), resource.getId())).thenReturn(Optional.of(read));
            when(users.findById(employee.getId())).thenReturn(Optional.of(employee));
            when(requests.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            var response = service.submit(new SubmitRequest(resource.getId(), PermissionLevel.WRITE, JUSTIFICATION, 14),
                    principal(employee));

            assertThat(response.status()).isEqualTo(AccessRequestStatus.PENDING);
            assertThat(response.permissionLevel()).isEqualTo(PermissionLevel.WRITE);
        }

        @Test
        void rejectsSecondPendingRequestForSameResource() {
            when(grants.effectiveGrant(employee.getId(), resource.getId())).thenReturn(Optional.empty());
            when(requests.existsPending(employee.getId(), resource.getId())).thenReturn(true);

            assertThatThrownBy(() -> service.submit(
                    new SubmitRequest(resource.getId(), PermissionLevel.READ, JUSTIFICATION, 7), principal(employee)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.DUPLICATE_PENDING_REQUEST));
        }

        @Test
        void persistsPendingRequestAndAuditsSubmission() {
            when(grants.effectiveGrant(employee.getId(), resource.getId())).thenReturn(Optional.empty());
            when(users.findById(employee.getId())).thenReturn(Optional.of(employee));
            when(requests.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

            var response = service.submit(new SubmitRequest(resource.getId(), PermissionLevel.READ, JUSTIFICATION, 7),
                    principal(employee));

            assertThat(response.durationDays()).isEqualTo(7);
            assertThat(response.allowedActions().cancel()).isTrue();
            assertThat(response.allowedActions().approve()).isFalse();
            ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
            verify(audit).record(entry.capture());
            assertThat(entry.getValue().action()).isEqualTo(AuditAction.REQUEST_SUBMITTED);
            assertThat(entry.getValue().actorId()).isEqualTo(employee.getId());
            assertThat(entry.getValue().resourceId()).isEqualTo(resource.getId());
            assertThat(entry.getValue().after()).containsEntry("status", "PENDING");
        }
    }

    @Nested
    class Approve {

        private AccessRequest request;

        @BeforeEach
        void pending() {
            request = pendingRequest(employee, resource, PermissionLevel.READ);
            when(requests.findByIdForUpdate(request.getId())).thenReturn(Optional.of(request));
        }

        @Test
        void approverWhoDoesNotOwnResourceIsDeniedAndTheAttemptIsAudited() {
            User otherApprover = user(Role.APPROVER);

            assertThatThrownBy(() -> service.approve(request.getId(), new DecisionRequest(null, null), principal(otherApprover)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.NOT_RESOURCE_APPROVER));

            ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
            verify(audit).recordIndependently(entry.capture());
            assertThat(entry.getValue().action()).isEqualTo(AuditAction.ACCESS_DENIED);
            assertThat(entry.getValue().outcome()).isEqualTo(AuditOutcome.FAILURE);
            verifyNoInteractions(grants);
            assertThat(request.getStatus()).isEqualTo(AccessRequestStatus.PENDING);
        }

        @Test
        void staleVersionIsRejectedBeforeAnyChange() {
            assertThatThrownBy(() -> service.approve(request.getId(), new DecisionRequest(null, 5L), principal(owner)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.CONCURRENT_MODIFICATION));
            verifyNoInteractions(grants);
        }

        @Test
        void archivedResourceCannotBeGranted() {
            resource.archive(NOW);

            assertThatThrownBy(() -> service.approve(request.getId(), new DecisionRequest(null, null), principal(owner)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.RESOURCE_ARCHIVED));
        }

        @Test
        void ownerApprovalCreatesGrantForRequestedLevelAndDuration() {
            when(users.findById(owner.getId())).thenReturn(Optional.of(owner));
            AccessGrant created = activeGrant(employee, resource, PermissionLevel.READ, NOW.plusSeconds(86400));
            when(grants.grantFromApprovedRequest(any(), any(), any(), any(), any(), any())).thenReturn(created);

            var response = service.approve(request.getId(), new DecisionRequest("Approved for INC-4411", null), principal(owner));

            assertThat(response.status()).isEqualTo(AccessRequestStatus.APPROVED);
            verify(grants).grantFromApprovedRequest(employee, resource, PermissionLevel.READ, null, request.getId(), owner);
            ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
            verify(audit).record(entry.capture());
            assertThat(entry.getValue().action()).isEqualTo(AuditAction.REQUEST_APPROVED);
            assertThat(entry.getValue().before()).containsEntry("status", "PENDING");
            assertThat(entry.getValue().after()).containsEntry("status", "APPROVED");
        }

        @Test
        void duplicateGrantFromGrantServiceAbortsTheApproval() {
            when(users.findById(owner.getId())).thenReturn(Optional.of(owner));
            when(grants.grantFromApprovedRequest(any(), any(), any(), any(), any(), any()))
                    .thenThrow(ApiException.conflict(ErrorCode.DUPLICATE_GRANT, "already has access"));

            assertThatThrownBy(() -> service.approve(request.getId(), new DecisionRequest(null, null), principal(owner)))
                    .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.DUPLICATE_GRANT));
            verify(audit, never()).record(any());
        }
    }

    @Test
    void administratorCannotApproveTheirOwnRequest() {
        User admin = user(Role.ADMIN);
        AccessRequest own = pendingRequest(admin, resource, PermissionLevel.READ);
        when(requests.findByIdForUpdate(own.getId())).thenReturn(Optional.of(own));

        assertThatThrownBy(() -> service.approve(own.getId(), new DecisionRequest(null, null), principal(admin)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.SELF_APPROVAL_FORBIDDEN));
        verifyNoInteractions(grants);
    }

    @Test
    void rejectionRequiresAComment() {
        assertThatThrownBy(() -> service.reject(java.util.UUID.randomUUID(), new DecisionRequest("  ", null), principal(owner)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.VALIDATION_FAILED));
        verifyNoInteractions(requests);
    }

    @Test
    void rejectionRecordsReviewerAndAudits() {
        AccessRequest request = pendingRequest(employee, resource, PermissionLevel.WRITE);
        when(requests.findByIdForUpdate(request.getId())).thenReturn(Optional.of(request));
        when(users.findById(owner.getId())).thenReturn(Optional.of(owner));

        var response = service.reject(request.getId(), new DecisionRequest("Missing change ticket", null), principal(owner));

        assertThat(response.status()).isEqualTo(AccessRequestStatus.REJECTED);
        assertThat(response.reviewComment()).isEqualTo("Missing change ticket");
        verify(audit).record(any(AuditEntry.class));
        verifyNoInteractions(grants);
    }

    @Test
    void staleVersionBlocksRejectionAndCancellation() {
        AccessRequest request = pendingRequest(employee, resource, PermissionLevel.READ);
        when(requests.findByIdForUpdate(request.getId())).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.reject(request.getId(), new DecisionRequest("Not justified", 9L), principal(owner)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.CONCURRENT_MODIFICATION));
        assertThatThrownBy(() -> service.cancel(request.getId(), 9L, principal(employee)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.CONCURRENT_MODIFICATION));
        assertThat(request.getStatus()).isEqualTo(AccessRequestStatus.PENDING);
    }

    @Test
    void allowedActionsReflectTheViewerAndTheResourceState() {
        AccessRequest request = pendingRequest(employee, resource, PermissionLevel.READ);

        var forOwner = AccessRequestDtos.AccessRequestResponse.from(request, principal(owner)).allowedActions();
        var forRequester = AccessRequestDtos.AccessRequestResponse.from(request, principal(employee)).allowedActions();
        assertThat(forOwner).isEqualTo(new AccessRequestDtos.AllowedActions(true, true, false));
        assertThat(forRequester).isEqualTo(new AccessRequestDtos.AllowedActions(false, false, true));

        resource.archive(NOW);
        var afterArchive = AccessRequestDtos.AccessRequestResponse.from(request, principal(owner)).allowedActions();
        assertThat(afterArchive.approve()).isFalse();
        assertThat(afterArchive.reject()).isFalse();
    }

    @Test
    void onlyTheRequesterCanCancel() {
        AccessRequest request = pendingRequest(employee, resource, PermissionLevel.READ);
        when(requests.findByIdForUpdate(request.getId())).thenReturn(Optional.of(request));

        assertThatThrownBy(() -> service.cancel(request.getId(), null, principal(owner)))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.ACCESS_DENIED));

        var response = service.cancel(request.getId(), null, principal(employee));
        assertThat(response.status()).isEqualTo(AccessRequestStatus.CANCELLED);
    }

    @Test
    void employeesHaveNoReviewQueue() {
        AuthenticatedUser actor = principal(employee);
        RequestQuery query = new RequestQuery(Scope.REVIEW, null, null, null, null, null, null);

        assertThatThrownBy(() -> AccessRequestService.specification(query, actor))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.ACCESS_DENIED));
    }

    @Test
    void durationPolicyIsOptionalWhenResourceHasNoMaximum() {
        ProtectedResource open = resource(owner, Sensitivity.LOW, null);
        AccessRequestService.enforceDurationPolicy(open, null);
        AccessRequestService.enforceDurationPolicy(open, 365);
        AccessRequestService.enforceDurationPolicy(resource, 30);
        assertThatThrownBy(() -> AccessRequestService.enforceDurationPolicy(resource, 31)).isInstanceOf(ApiException.class);
    }
}
