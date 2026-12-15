package com.accessflow.auth;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditOutcome;
import com.accessflow.audit.AuditService;
import com.accessflow.auth.AuthDtos.LoginRequest;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository users;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private LoginStateService loginState;
    @Mock
    private RefreshTokenService refreshTokens;
    @Mock
    private TokenService tokenService;
    @Mock
    private AuditService audit;

    private AuthService service;
    private User user;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn("{bcrypt}dummy");
        service = new AuthService(users, passwordEncoder, loginState, refreshTokens, tokenService, audit,
                Clock.fixed(NOW, ZoneOffset.UTC));
        user = user(Role.EMPLOYEE);
    }

    private static ErrorCode codeOf(Throwable t) {
        return ((ApiException) t).code();
    }

    @Test
    void unknownAccountStillPaysThePasswordHashingCost() {
        when(users.findByEmail("ghost@test.local")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("Ghost@Test.local", "whatever"), null, null))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.INVALID_CREDENTIALS))
                .hasMessage("Invalid email or password.");
        // a hash comparison runs even though there is no account, so timing does not reveal registered emails
        verify(passwordEncoder).matches("whatever", "{bcrypt}dummy");
        verify(audit).recordIndependently(any(AuditEntry.class));
    }

    @Test
    void wrongPasswordIsCountedAndAuditedWithTheSameGenericMessage() {
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("bad", user.getPasswordHash())).thenReturn(false);
        when(loginState.recordFailure(user.getId())).thenReturn(false);

        assertThatThrownBy(() -> service.login(new LoginRequest(user.getEmail(), "bad"), null, null))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.INVALID_CREDENTIALS))
                .hasMessage("Invalid email or password.");
        verify(loginState).recordFailure(user.getId());
        verify(refreshTokens, never()).issue(any(), any(), any());
    }

    @Test
    void failureThatTriggersLockoutIsAuditedAsAccountLocked() {
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("bad", user.getPasswordHash())).thenReturn(false);
        when(loginState.recordFailure(user.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.login(new LoginRequest(user.getEmail(), "bad"), null, null))
                .isInstanceOf(ApiException.class);

        ArgumentCaptor<AuditEntry> entries = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit, times(2)).recordIndependently(entries.capture());
        assertThat(entries.getAllValues()).extracting(AuditEntry::action)
                .containsExactly(AuditAction.LOGIN_FAILED, AuditAction.ACCOUNT_LOCKED);
    }

    @Test
    void lockedAccountIsRejectedEvenWithTheCorrectPassword() {
        user.recordFailedLogin(NOW, 1, Duration.ofMinutes(15));
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.login(new LoginRequest(user.getEmail(), "correct"), null, null))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.ACCOUNT_LOCKED))
                .hasMessageContaining("15 minutes");
        verify(passwordEncoder, never()).matches(eq("correct"), eq(user.getPasswordHash()));
        assertFailedLoginAudited();
    }

    @Test
    void disabledAccountCannotSignIn() {
        user.changeEnabled(false, NOW);
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.login(new LoginRequest(user.getEmail(), "correct"), null, null))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.INVALID_CREDENTIALS));
        verify(refreshTokens, never()).issue(any(), any(), any());
        assertFailedLoginAudited();
    }

    private void assertFailedLoginAudited() {
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit).recordIndependently(entry.capture());
        assertThat(entry.getValue().action()).isEqualTo(AuditAction.LOGIN_FAILED);
        assertThat(entry.getValue().outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(entry.getValue().actorId()).isEqualTo(user.getId());
    }

    @Test
    void successfulLoginIssuesBothTokensAndResetsFailures() {
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("correct", user.getPasswordHash())).thenReturn(true);
        when(refreshTokens.issue(user.getId(), "10.1.1.1", "JUnit"))
                .thenReturn(new RefreshTokenService.IssuedRefreshToken(UUID.randomUUID(), "refresh-raw", NOW.plus(Duration.ofDays(7))));
        when(tokenService.issueAccessToken(user)).thenReturn(new TokenService.IssuedToken("jwt", NOW.plus(Duration.ofMinutes(15))));

        AuthService.Session session = service.login(new LoginRequest(user.getEmail(), "correct"), "10.1.1.1", "JUnit");

        assertThat(session.body().accessToken()).isEqualTo("jwt");
        assertThat(session.body().expiresIn()).isEqualTo(900);
        assertThat(session.body().user().email()).isEqualTo(user.getEmail());
        assertThat(session.refreshToken()).isEqualTo("refresh-raw");
        verify(loginState).recordSuccess(user.getId());
    }

    @Test
    void remainingLockTimeIsRoundedUpToWholeMinutes() {
        assertThat(AuthService.minutesUntil(NOW, NOW.plus(Duration.ofMinutes(15)))).isEqualTo(15);
        assertThat(AuthService.minutesUntil(NOW, NOW.plus(Duration.ofSeconds(14 * 60 + 10)))).isEqualTo(15);
        assertThat(AuthService.minutesUntil(NOW, NOW.plusSeconds(5))).isEqualTo(1);
        assertThat(AuthService.minutesUntil(NOW, NOW.minusSeconds(5))).isEqualTo(1);
    }

    @Test
    void reusedRefreshTokenIsRejectedAndAudited() {
        when(refreshTokens.rotate("stolen", null, null))
                .thenReturn(new RefreshTokenService.Rotation(RefreshTokenService.Rotation.Status.REUSE_DETECTED, user.getId(), null));

        assertThatThrownBy(() -> service.refresh("stolen", null, null))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN));
        ArgumentCaptor<AuditEntry> entry = ArgumentCaptor.forClass(AuditEntry.class);
        verify(audit).recordIndependently(entry.capture());
        assertThat(entry.getValue().action()).isEqualTo(AuditAction.REFRESH_TOKEN_REUSE_DETECTED);
    }

    @Test
    void refreshForADisabledUserFails() {
        user.changeEnabled(false, NOW);
        var successor = new RefreshTokenService.IssuedRefreshToken(UUID.randomUUID(), "next", NOW.plus(Duration.ofDays(7)));
        when(refreshTokens.rotate("raw", null, null))
                .thenReturn(new RefreshTokenService.Rotation(RefreshTokenService.Rotation.Status.ROTATED, user.getId(), successor));
        when(users.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.refresh("raw", null, null))
                .satisfies(e -> assertThat(codeOf(e)).isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN));
        verify(tokenService, never()).issueAccessToken(any());
    }
}
