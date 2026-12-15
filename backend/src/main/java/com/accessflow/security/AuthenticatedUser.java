package com.accessflow.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * The caller of the current request, derived from the validated access token. Controllers
 * receive it as a method argument and pass it explicitly into services, which keeps business
 * logic free of thread-local security lookups and easy to unit test.
 */
public record AuthenticatedUser(UUID id, String email, String fullName, Role role) {

    public static final String CLAIM_EMAIL = "email";
    public static final String CLAIM_NAME = "name";
    public static final String CLAIM_ROLE = "role";

    public static AuthenticatedUser fromJwt(Jwt jwt) {
        return new AuthenticatedUser(
                UUID.fromString(jwt.getSubject()),
                jwt.getClaimAsString(CLAIM_EMAIL),
                jwt.getClaimAsString(CLAIM_NAME),
                Role.valueOf(jwt.getClaimAsString(CLAIM_ROLE)));
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public boolean hasAtLeast(Role required) {
        return role.atLeast(required);
    }
}
