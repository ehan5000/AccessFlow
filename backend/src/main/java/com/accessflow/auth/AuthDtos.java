package com.accessflow.auth;

import com.accessflow.user.UserResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password) {

        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=***]";
        }
    }

    /**
     * The access token is returned in the body and held only in browser memory by the SPA.
     * The refresh token is never in the body: it travels in an HttpOnly cookie that scripts cannot read.
     */
    public record TokenResponse(String accessToken, String tokenType, Instant expiresAt, long expiresIn, UserResponse user) {
    }
}
