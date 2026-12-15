package com.accessflow.security;

import com.accessflow.auth.TokenService;
import com.accessflow.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real signing and verification (no mocks): the token format is a security boundary. */
class JwtTokenTest {

    private final JwtConfig config = new JwtConfig();
    private SecurityProperties properties;
    private SecretKey key;
    private JwtDecoder decoder;
    private User user;

    private static String randomSecret() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static SecurityProperties props(String secret, String issuer, String audience, boolean ephemeral) {
        return new SecurityProperties(
                new SecurityProperties.Jwt(secret, issuer, audience, Duration.ofMinutes(15), Duration.ofDays(7), ephemeral),
                new SecurityProperties.Login(5, Duration.ofMinutes(15)),
                new SecurityProperties.RefreshCookie("af_refresh", true, "/api/v1/auth"),
                new SecurityProperties.Cors(List.of()));
    }

    private TokenService tokenService(SecurityProperties p, SecretKey signingKey, Clock clock) {
        return new TokenService(config.jwtEncoder(signingKey), p, clock);
    }

    @BeforeEach
    void setUp() {
        properties = props(randomSecret(), "accessflow", "accessflow-api", false);
        key = config.jwtSigningKey(properties);
        decoder = config.jwtDecoder(key, properties);
        user = new User("ada@test.local", "Ada Lovelace", "{noop}x", Role.APPROVER, "Engineering", null, Instant.now());
    }

    @Test
    void issuedTokenCarriesIdentityAndRoleClaims() {
        String token = tokenService(properties, key, Clock.systemUTC()).issueAccessToken(user).value();

        Jwt jwt = decoder.decode(token);
        AuthenticatedUser principal = AuthenticatedUser.fromJwt(jwt);
        assertThat(principal.id()).isEqualTo(user.getId());
        assertThat(principal.email()).isEqualTo("ada@test.local");
        assertThat(principal.role()).isEqualTo(Role.APPROVER);
        assertThat(jwt.getAudience()).containsExactly("accessflow-api");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(jwt.getId()).isNotBlank();
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        SecurityProperties attacker = props(randomSecret(), "accessflow", "accessflow-api", false);
        String forged = tokenService(attacker, config.jwtSigningKey(attacker), Clock.systemUTC()).issueAccessToken(user).value();

        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedPayloadIsRejected() {
        String token = tokenService(properties, key, Clock.systemUTC()).issueAccessToken(user).value();
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1])).replace("APPROVER", "ADMIN");
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes()) + "." + parts[2];

        assertThatThrownBy(() -> decoder.decode(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        Clock twoHoursAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(2)), ZoneOffset.UTC);
        String token = tokenService(properties, key, twoHoursAgo).issueAccessToken(user).value();

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class).hasMessageContaining("expired");
    }

    @Test
    void tokenForAnotherAudienceOrIssuerIsRejected() {
        String otherAudience = tokenService(props(null, "accessflow", "some-other-api", true), key, Clock.systemUTC())
                .issueAccessToken(user).value();
        String otherIssuer = tokenService(props(null, "someone-else", "accessflow-api", true), key, Clock.systemUTC())
                .issueAccessToken(user).value();

        assertThatThrownBy(() -> decoder.decode(otherAudience)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(otherIssuer)).isInstanceOf(JwtException.class);
    }

    @Test
    void missingSecretFailsStartupUnlessEphemeralKeysAreExplicitlyAllowed() {
        assertThatThrownBy(() -> config.jwtSigningKey(props("", "accessflow", "accessflow-api", false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
        assertThat(config.jwtSigningKey(props("", "accessflow", "accessflow-api", true)).getEncoded()).hasSize(32);
    }

    @Test
    void secretShorterThan256BitsIsRefused() {
        String short128 = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> config.jwtSigningKey(props(short128, "accessflow", "accessflow-api", false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("256 bits");
    }
}
