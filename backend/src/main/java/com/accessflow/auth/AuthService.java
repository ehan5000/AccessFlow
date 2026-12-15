package com.accessflow.auth;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditService;
import com.accessflow.auth.AuthDtos.LoginRequest;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.common.text.Timestamps;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import com.accessflow.user.UserResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Login, refresh and logout.
 *
 * <p>This class is deliberately not transactional as a whole: the pieces that must persist even
 * when authentication fails (failed-attempt counters, lockouts, audit records, family revocation
 * on token reuse) commit in their own transactions before the failure is reported.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String GENERIC_FAILURE = "Invalid email or password.";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final LoginStateService loginState;
    private final RefreshTokenService refreshTokens;
    private final TokenService tokenService;
    private final AuditService audit;
    private final Clock clock;
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, LoginStateService loginState,
                       RefreshTokenService refreshTokens, TokenService tokenService, AuditService audit, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.loginState = loginState;
        this.refreshTokens = refreshTokens;
        this.tokenService = tokenService;
        this.audit = audit;
        this.clock = clock;
        // Verified against when the account does not exist, so response time does not reveal
        // which email addresses are registered.
        this.dummyHash = passwordEncoder.encode("timing-equalization-" + UUID.randomUUID());
    }

    public Session login(LoginRequest request, String ip, String userAgent) {
        String email = User.normalizeEmail(request.email());
        Optional<User> found = users.findByEmail(email);
        Instant now = clock.instant();

        if (found.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyHash);
            recordFailure(null, email, "Login failed: unknown account " + email);
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, GENERIC_FAILURE);
        }
        User user = found.get();
        if (!user.isEnabled()) {
            passwordEncoder.matches(request.password(), dummyHash);
            recordFailure(user.getId(), email, "Login failed: account disabled");
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, GENERIC_FAILURE);
        }
        if (user.isLocked(now)) {
            recordFailure(user.getId(), email, "Login rejected: account locked until " + Timestamps.readable(user.getLockedUntil()));
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED, "This account is temporarily locked after repeated failed "
                    + "sign-in attempts. Try again in " + minutesUntil(now, user.getLockedUntil()) + " minutes.");
        }
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            boolean lockedNow = loginState.recordFailure(user.getId());
            recordFailure(user.getId(), email, "Login failed: wrong password");
            if (lockedNow) {
                audit.recordIndependently(AuditEntry.of(AuditAction.ACCOUNT_LOCKED).failure()
                        .actor(user.getId(), email).entity("User", user.getId())
                        .summary("Account locked after repeated failed sign-in attempts"));
            }
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, GENERIC_FAILURE);
        }

        loginState.recordSuccess(user.getId());
        RefreshTokenService.IssuedRefreshToken refresh = refreshTokens.issue(user.getId(), ip, userAgent);
        audit.recordIndependently(AuditEntry.of(AuditAction.LOGIN_SUCCEEDED)
                .actor(user.getId(), email).entity("User", user.getId())
                .summary(user.getFullName() + " signed in"));
        return session(user, refresh);
    }

    public Session refresh(String rawRefreshToken, String ip, String userAgent) {
        RefreshTokenService.Rotation rotation = refreshTokens.rotate(rawRefreshToken, ip, userAgent);
        switch (rotation.status()) {
            case REUSE_DETECTED -> {
                // Operations alert on this exact phrase (CloudWatch metric filter in infra/terraform).
                log.warn("Refresh token reuse detected for user {}; revoked the token family", rotation.userId());
                audit.recordIndependently(AuditEntry.of(AuditAction.REFRESH_TOKEN_REUSE_DETECTED).failure()
                        .actor(rotation.userId(), null).entity("User", rotation.userId())
                        .summary("A previously used refresh token was presented; all sessions in its family were revoked"));
                throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN, "Session is no longer valid. Please sign in again.");
            }
            case INVALID -> throw new ApiException(ErrorCode.INVALID_REFRESH_TOKEN, "Session is no longer valid. Please sign in again.");
            default -> {
                // rotated: continue below
            }
        }
        User user = users.findById(rotation.userId())
                .filter(User::isEnabled)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN, "Session is no longer valid. Please sign in again."));
        return session(user, rotation.successor());
    }

    public void logout(String rawRefreshToken) {
        refreshTokens.revoke(rawRefreshToken).ifPresent(userId ->
                audit.recordIndependently(AuditEntry.of(AuditAction.LOGOUT)
                        .actor(userId, users.findById(userId).map(User::getEmail).orElse(null))
                        .entity("User", userId)
                        .summary("Signed out")));
    }

    public UserResponse currentUser(UUID userId) {
        return users.findById(userId)
                .map(user -> UserResponse.from(user, clock.instant()))
                .orElseThrow(() -> ApiException.notFound("User", userId));
    }

    private Session session(User user, RefreshTokenService.IssuedRefreshToken refresh) {
        TokenService.IssuedToken access = tokenService.issueAccessToken(user);
        long expiresIn = Duration.between(clock.instant(), access.expiresAt()).toSeconds();
        AuthDtos.TokenResponse body = new AuthDtos.TokenResponse(access.value(), "Bearer", access.expiresAt(), expiresIn,
                UserResponse.from(user, clock.instant()));
        return new Session(body, refresh.value(), refresh.expiresAt());
    }

    private void recordFailure(UUID userId, String email, String summary) {
        audit.recordIndependently(AuditEntry.of(AuditAction.LOGIN_FAILED).failure()
                .actor(userId, email).entity("User", userId).summary(summary));
    }

    /** Whole minutes remaining, rounded up, so "14m 10s" reads as 15 and exactly 15m stays 15. */
    static long minutesUntil(Instant now, Instant until) {
        long seconds = Math.max(0, Duration.between(now, until).toSeconds());
        return Math.max(1, (seconds + 59) / 60);
    }

    /** Result of a successful authentication: the response body plus the refresh token for the cookie. */
    public record Session(AuthDtos.TokenResponse body, String refreshToken, Instant refreshExpiresAt) {
    }
}
