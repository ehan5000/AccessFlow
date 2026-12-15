package com.accessflow.auth;

import com.accessflow.common.domain.Ids;
import com.accessflow.security.SecurityProperties;
import com.accessflow.user.UserSecurityChangedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh-token rotation with reuse detection (OAuth 2.0 Security BCP, section 4.14).
 *
 * <p>Every refresh consumes the presented token and issues a successor in the same family.
 * If an already-rotated token is ever presented again, it has been copied by someone, so the
 * entire family is revoked and both the attacker and the legitimate user must log in again.
 */
@Service
public class RefreshTokenService {

    static final String REASON_ROTATED = "ROTATED";
    static final String REASON_REUSE = "REUSE_DETECTED";
    static final String REASON_LOGOUT = "LOGOUT";
    static final String REASON_SECURITY_CHANGE = "SECURITY_CHANGE";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository repository;
    private final SecurityProperties properties;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository repository, SecurityProperties properties, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public IssuedRefreshToken issue(UUID userId, String ip, String userAgent) {
        return issueInFamily(userId, Ids.newId(), ip, userAgent);
    }

    /**
     * Consumes {@code rawToken}. The transaction always commits (so a family revocation on reuse
     * is persisted); the caller turns a non-ROTATED outcome into an authentication failure.
     */
    @Transactional
    public Rotation rotate(String rawToken, String ip, String userAgent) {
        if (rawToken == null || rawToken.isBlank()) {
            return Rotation.invalid();
        }
        Instant now = clock.instant();
        Optional<RefreshToken> found = repository.findByTokenHashForUpdate(hash(rawToken));
        if (found.isEmpty()) {
            return Rotation.invalid();
        }
        RefreshToken token = found.get();
        if (token.getRevokedAt() != null) {
            // Only a token that was already exchanged proves a copy exists. Tokens revoked by an
            // earlier detection (or logout) are merely invalid: re-reporting them would turn one
            // compromise into a stream of incidents every time the legitimate client retries.
            if (REASON_ROTATED.equals(token.getRevokedReason())) {
                repository.revokeFamily(token.getFamilyId(), now, REASON_REUSE);
                return new Rotation(Rotation.Status.REUSE_DETECTED, token.getUserId(), null);
            }
            return Rotation.invalid();
        }
        if (!token.isActive(now)) {
            return Rotation.invalid();
        }
        IssuedRefreshToken successor = issueInFamily(token.getUserId(), token.getFamilyId(), ip, userAgent);
        token.rotateTo(successor.id(), now);
        return new Rotation(Rotation.Status.ROTATED, token.getUserId(), successor);
    }

    /** Logout: revoke the presented token's whole family (this device's session chain). */
    @Transactional
    public Optional<UUID> revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return repository.findByTokenHashForUpdate(hash(rawToken)).map(token -> {
            repository.revokeFamily(token.getFamilyId(), clock.instant(), REASON_LOGOUT);
            return token.getUserId();
        });
    }

    /** Role change or deactivation: every existing session must re-authenticate. */
    @EventListener
    @Transactional
    public void onUserSecurityChanged(UserSecurityChangedEvent event) {
        repository.revokeAllForUser(event.userId(), clock.instant(), REASON_SECURITY_CHANGE);
    }

    private IssuedRefreshToken issueInFamily(UUID userId, UUID familyId, String ip, String userAgent) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwt().refreshTokenTtl());
        RefreshToken token = repository.save(new RefreshToken(userId, hash(raw), familyId, now, expiresAt, ip, userAgent));
        return new IssuedRefreshToken(token.getId(), raw, expiresAt);
    }

    static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public record IssuedRefreshToken(UUID id, String value, Instant expiresAt) {
    }

    public record Rotation(Status status, UUID userId, IssuedRefreshToken successor) {

        public enum Status { ROTATED, INVALID, REUSE_DETECTED }

        static Rotation invalid() {
            return new Rotation(Status.INVALID, null, null);
        }
    }
}
