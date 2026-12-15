package com.accessflow.auth;

import com.accessflow.security.SecurityProperties;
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
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    @Mock
    private RefreshTokenRepository repository;

    private RefreshTokenService service;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        SecurityProperties properties = new SecurityProperties(
                new SecurityProperties.Jwt("unused", "accessflow", "accessflow-api", Duration.ofMinutes(15), Duration.ofDays(7), false),
                new SecurityProperties.Login(5, Duration.ofMinutes(15)),
                new SecurityProperties.RefreshCookie("af_refresh", true, "/api/v1/auth"),
                new SecurityProperties.Cors(List.of()));
        service = new RefreshTokenService(repository, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void storesOnlyAHashOfTheIssuedToken() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RefreshTokenService.IssuedRefreshToken issued = service.issue(userId, "10.0.0.1", "JUnit");

        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(saved.capture());
        assertThat(issued.value()).hasSizeGreaterThanOrEqualTo(43); // 256 bits, base64url
        assertThat(issued.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        assertThat(RefreshTokenService.hash(issued.value())).hasSize(64).isNotEqualTo(issued.value());
        assertThat(saved.getValue().getUserId()).isEqualTo(userId);
    }

    @Test
    void tokensAreUnpredictable() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        assertThat(service.issue(userId, null, null).value()).isNotEqualTo(service.issue(userId, null, null).value());
    }

    @Test
    void validTokenIsRotatedIntoTheSameFamily() {
        RefreshToken current = new RefreshToken(userId, RefreshTokenService.hash("raw"), UUID.randomUUID(), NOW.minusSeconds(60),
                NOW.plus(Duration.ofDays(1)), null, null);
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash("raw"))).thenReturn(Optional.of(current));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        RefreshTokenService.Rotation rotation = service.rotate("raw", null, null);

        assertThat(rotation.status()).isEqualTo(RefreshTokenService.Rotation.Status.ROTATED);
        assertThat(rotation.userId()).isEqualTo(userId);
        assertThat(current.getRevokedReason()).isEqualTo(RefreshTokenService.REASON_ROTATED);
        assertThat(current.getReplacedById()).isEqualTo(rotation.successor().id());
        ArgumentCaptor<RefreshToken> successor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(successor.capture());
        assertThat(successor.getValue().getFamilyId()).isEqualTo(current.getFamilyId());
    }

    @Test
    void presentingARotatedTokenAgainRevokesTheWholeFamily() {
        UUID family = UUID.randomUUID();
        RefreshToken stolen = new RefreshToken(userId, RefreshTokenService.hash("raw"), family, NOW.minusSeconds(600),
                NOW.plus(Duration.ofDays(1)), null, null);
        stolen.rotateTo(UUID.randomUUID(), NOW.minusSeconds(300));
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash("raw"))).thenReturn(Optional.of(stolen));

        RefreshTokenService.Rotation rotation = service.rotate("raw", null, null);

        assertThat(rotation.status()).isEqualTo(RefreshTokenService.Rotation.Status.REUSE_DETECTED);
        assertThat(rotation.successor()).isNull();
        verify(repository).revokeFamily(family, NOW, RefreshTokenService.REASON_REUSE);
        verify(repository, never()).save(any());
    }

    @Test
    void tokenRevokedByLogoutIsInvalidButNotTreatedAsTheft() {
        RefreshToken loggedOut = new RefreshToken(userId, RefreshTokenService.hash("raw"), UUID.randomUUID(), NOW.minusSeconds(600),
                NOW.plus(Duration.ofDays(1)), null, null);
        loggedOut.revoke(NOW.minusSeconds(10), RefreshTokenService.REASON_LOGOUT);
        when(repository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(loggedOut));

        assertThat(service.rotate("raw", null, null).status()).isEqualTo(RefreshTokenService.Rotation.Status.INVALID);
        verify(repository, never()).revokeFamily(any(), any(), eq(RefreshTokenService.REASON_REUSE));
    }

    @Test
    void tokenAlreadyRevokedByReuseDetectionIsNotReportedAsANewIncident() {
        RefreshToken sibling = new RefreshToken(userId, RefreshTokenService.hash("raw"), UUID.randomUUID(), NOW.minusSeconds(600),
                NOW.plus(Duration.ofDays(1)), null, null);
        sibling.revoke(NOW.minusSeconds(10), RefreshTokenService.REASON_REUSE);
        when(repository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(sibling));

        assertThat(service.rotate("raw", null, null).status()).isEqualTo(RefreshTokenService.Rotation.Status.INVALID);
        verify(repository, never()).revokeFamily(any(), any(), any());
    }

    @Test
    void expiredUnknownAndMissingTokensAreInvalid() {
        RefreshToken expired = new RefreshToken(userId, RefreshTokenService.hash("old"), UUID.randomUUID(),
                NOW.minus(Duration.ofDays(8)), NOW.minusSeconds(1), null, null);
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash("old"))).thenReturn(Optional.of(expired));
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash("unknown"))).thenReturn(Optional.empty());

        assertThat(service.rotate("old", null, null).status()).isEqualTo(RefreshTokenService.Rotation.Status.INVALID);
        assertThat(service.rotate("unknown", null, null).status()).isEqualTo(RefreshTokenService.Rotation.Status.INVALID);
        assertThat(service.rotate(null, null, null).status()).isEqualTo(RefreshTokenService.Rotation.Status.INVALID);
        assertThat(service.rotate(" ", null, null).status()).isEqualTo(RefreshTokenService.Rotation.Status.INVALID);
    }

    @Test
    void logoutRevokesTheFamilyOfThePresentedToken() {
        UUID family = UUID.randomUUID();
        RefreshToken token = new RefreshToken(userId, RefreshTokenService.hash("raw"), family, NOW, NOW.plus(Duration.ofDays(1)), null, null);
        when(repository.findByTokenHashForUpdate(RefreshTokenService.hash("raw"))).thenReturn(Optional.of(token));

        assertThat(service.revoke("raw")).contains(userId);
        verify(repository).revokeFamily(family, NOW, RefreshTokenService.REASON_LOGOUT);
        assertThat(service.revoke(null)).isEmpty();
    }
}
