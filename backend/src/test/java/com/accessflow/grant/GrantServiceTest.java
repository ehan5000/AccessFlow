package com.accessflow.grant;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditService;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.activeGrant;
import static com.accessflow.support.TestEntities.principal;
import static com.accessflow.support.TestEntities.resource;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GrantServiceTest {

    @Mock
    private AccessGrantRepository grants;
    @Mock
    private UserRepository users;
    @Mock
    private AuditService audit;

    private GrantService service;
    private User employee;
    private User owner;
    private ProtectedResource resource;

    @BeforeEach
    void setUp() {
        service = new GrantService(grants, users, audit, Clock.fixed(NOW, ZoneOffset.UTC));
        employee = user(Role.EMPLOYEE);
        owner = user(Role.APPROVER);
        resource = resource(owner, Sensitivity.HIGH, 30);
    }

    @Test
    void newGrantGetsExpiryFromRequestedDuration() {
        when(grants.findActiveForUpdate(employee.getId(), resource.getId())).thenReturn(Optional.empty());
        when(grants.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        AccessGrant grant = service.grantFromApprovedRequest(employee, resource, PermissionLevel.READ, 14, UUID.randomUUID(), owner);

        assertThat(grant.getStatus()).isEqualTo(GrantStatus.ACTIVE);
        assertThat(grant.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
        assertThat(grant.getGrantedBy()).isEqualTo(owner);
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit).record(entry.capture());
        assertThat(entry.getValue().action()).isEqualTo(AuditAction.GRANT_CREATED);
    }

    @Test
    void permanentGrantHasNoExpiry() {
        when(grants.findActiveForUpdate(employee.getId(), resource.getId())).thenReturn(Optional.empty());
        when(grants.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        AccessGrant grant = service.grantFromApprovedRequest(employee, resource, PermissionLevel.READ, null, UUID.randomUUID(), owner);

        assertThat(grant.getExpiresAt()).isNull();
    }

    @Test
    void equalOrHigherExistingGrantMakesTheApprovalADuplicate() {
        AccessGrant admin = activeGrant(employee, resource, PermissionLevel.ADMIN, null);
        when(grants.findActiveForUpdate(employee.getId(), resource.getId())).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> service.grantFromApprovedRequest(employee, resource, PermissionLevel.WRITE, 7, UUID.randomUUID(), owner))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.DUPLICATE_GRANT);
        verify(grants, never()).saveAndFlush(any());
        assertThat(admin.getStatus()).isEqualTo(GrantStatus.ACTIVE);
    }

    @Test
    void lowerExistingGrantIsSupersededByTheUpgrade() {
        AccessGrant read = activeGrant(employee, resource, PermissionLevel.READ, null);
        when(grants.findActiveForUpdate(employee.getId(), resource.getId())).thenReturn(Optional.of(read));
        when(grants.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        AccessGrant write = service.grantFromApprovedRequest(employee, resource, PermissionLevel.WRITE, 7, UUID.randomUUID(), owner);

        assertThat(read.getStatus()).isEqualTo(GrantStatus.SUPERSEDED);
        assertThat(read.getEndedBy()).isEqualTo(owner);
        assertThat(write.getPermissionLevel()).isEqualTo(PermissionLevel.WRITE);
        // the old row must be flushed out of ACTIVE before the new ACTIVE row is inserted (partial unique index)
        verify(grants).flush();
        ArgumentCaptor<AuditEntry> entries = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit, times(2)).record(entries.capture());
        assertThat(entries.getAllValues()).extracting(AuditEntry::action)
                .containsExactly(AuditAction.GRANT_SUPERSEDED, AuditAction.GRANT_CREATED);
    }

    @Test
    void lapsedGrantNotYetProcessedByTheJobIsExpiredRatherThanTreatedAsDuplicate() {
        AccessGrant lapsed = activeGrant(employee, resource, PermissionLevel.ADMIN, NOW.minusSeconds(1));
        when(grants.findActiveForUpdate(employee.getId(), resource.getId())).thenReturn(Optional.of(lapsed));
        when(grants.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        service.grantFromApprovedRequest(employee, resource, PermissionLevel.READ, 7, UUID.randomUUID(), owner);

        assertThat(lapsed.getStatus()).isEqualTo(GrantStatus.EXPIRED);
        assertThat(lapsed.getEndedBy()).isNull();
        assertThat(lapsed.getEndReason()).isEqualTo("Time limit reached");
    }

    @Test
    void effectiveGrantReturnsAGrantThatHasNotExpired() {
        AccessGrant current = activeGrant(employee, resource, PermissionLevel.WRITE, NOW.plusSeconds(1));
        when(grants.findActive(employee.getId(), resource.getId())).thenReturn(Optional.of(current));

        assertThat(service.effectiveGrant(employee.getId(), resource.getId())).contains(current);
    }

    @Test
    void revokeWithAStaleVersionChangesNothing() {
        AccessGrant grant = activeGrant(employee, resource, PermissionLevel.READ, null);
        when(grants.findById(grant.getId())).thenReturn(Optional.of(grant));

        assertThatThrownBy(() -> service.revoke(grant.getId(), new GrantDtos.RevokeRequest("No longer needed", 7L), principal(owner)))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.CONCURRENT_MODIFICATION);
        assertThat(grant.getStatus()).isEqualTo(GrantStatus.ACTIVE);
        verifyNoInteractions(audit);
    }

    @Test
    void effectiveGrantIgnoresGrantsPastTheirExpiry() {
        when(grants.findActive(employee.getId(), resource.getId()))
                .thenReturn(Optional.of(activeGrant(employee, resource, PermissionLevel.READ, NOW)));

        assertThat(service.effectiveGrant(employee.getId(), resource.getId())).isEmpty();
    }

    @Test
    void onlyOwnerOrAdministratorMayRevoke() {
        AccessGrant grant = activeGrant(employee, resource, PermissionLevel.READ, null);
        when(grants.findById(grant.getId())).thenReturn(Optional.of(grant));
        User otherApprover = user(Role.APPROVER);

        assertThatThrownBy(() -> service.revoke(grant.getId(), new GrantDtos.RevokeRequest("Not needed", null), principal(otherApprover)))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.NOT_RESOURCE_APPROVER);
        verify(audit).recordIndependently(any());
        assertThat(grant.getStatus()).isEqualTo(GrantStatus.ACTIVE);
    }

    @Test
    void ownerRevokesWithReason() {
        AccessGrant grant = activeGrant(employee, resource, PermissionLevel.READ, null);
        when(grants.findById(grant.getId())).thenReturn(Optional.of(grant));
        when(users.getReferenceById(owner.getId())).thenReturn(owner);

        var response = service.revoke(grant.getId(), new GrantDtos.RevokeRequest("  Project completed ", null), principal(owner));

        assertThat(response.status()).isEqualTo(GrantStatus.REVOKED);
        assertThat(response.endReason()).isEqualTo("Project completed");
        assertThat(response.endedBy().id()).isEqualTo(owner.getId());
    }

    @Test
    void revokingAnEndedGrantIsAnInvalidTransition() {
        AccessGrant grant = activeGrant(employee, resource, PermissionLevel.READ, null);
        grant.end(GrantStatus.EXPIRED, null, "Time limit reached", NOW);
        when(grants.findById(grant.getId())).thenReturn(Optional.of(grant));
        when(users.getReferenceById(owner.getId())).thenReturn(owner);

        assertThatThrownBy(() -> service.revoke(grant.getId(), new GrantDtos.RevokeRequest("Cleanup", null), principal(owner)))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
    }

    @Test
    void expiryJobEndsEveryClaimedGrantAndAuditsAsSystem() {
        AccessGrant first = activeGrant(employee, resource, PermissionLevel.READ, NOW.minusSeconds(60));
        AccessGrant second = activeGrant(owner, resource, PermissionLevel.WRITE, NOW.minusSeconds(5));
        when(grants.lockDueForExpiry(NOW, 100)).thenReturn(List.of(first.getId(), second.getId()));
        when(grants.findByIdIn(List.of(first.getId(), second.getId()))).thenReturn(List.of(first, second));

        int expired = service.expireDueGrants(100);

        assertThat(expired).isEqualTo(2);
        assertThat(first.getStatus()).isEqualTo(GrantStatus.EXPIRED);
        assertThat(second.getStatus()).isEqualTo(GrantStatus.EXPIRED);
        ArgumentCaptor<AuditEntry> entries = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit, times(2)).record(entries.capture());
        assertThat(entries.getAllValues()).allSatisfy(e -> {
            assertThat(e.action()).isEqualTo(AuditAction.GRANT_EXPIRED);
            assertThat(e.actorEmail()).isEqualTo("system");
        });
    }

    @Test
    void expiryJobWithNothingDueDoesNothing() {
        when(grants.lockDueForExpiry(NOW, 100)).thenReturn(List.of());

        assertThat(service.expireDueGrants(100)).isZero();
        verify(grants, never()).findByIdIn(any());
    }
}
