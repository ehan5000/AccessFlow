package com.accessflow.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Externalized security settings. Secrets (the JWT signing key) are injected from the
 * environment, which in AWS is populated from Secrets Manager by the ECS task definition.
 */
@ConfigurationProperties("accessflow.security")
public record SecurityProperties(
        @DefaultValue Jwt jwt,
        @DefaultValue Login login,
        @DefaultValue RefreshCookie refreshCookie,
        @DefaultValue Cors cors) {

    /**
     * @param secret               Base64-encoded HMAC key, at least 256 bits
     * @param allowEphemeralSecret local development only: generate a random key when none is set
     */
    public record Jwt(
            String secret,
            @DefaultValue("accessflow") String issuer,
            @DefaultValue("accessflow-api") String audience,
            @DefaultValue("15m") Duration accessTokenTtl,
            @DefaultValue("7d") Duration refreshTokenTtl,
            @DefaultValue("false") boolean allowEphemeralSecret) {
    }

    public record Login(
            @DefaultValue("5") int maxFailedAttempts,
            @DefaultValue("15m") Duration lockDuration) {
    }

    public record RefreshCookie(
            @DefaultValue("af_refresh") String name,
            @DefaultValue("true") boolean secure,
            @DefaultValue("/api/v1/auth") String path) {
    }

    public record Cors(@DefaultValue List<String> allowedOrigins) {
    }
}
