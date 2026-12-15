package com.accessflow.auth;

import com.accessflow.auth.AuthDtos.LoginRequest;
import com.accessflow.auth.AuthDtos.TokenResponse;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.SecurityProperties;
import com.accessflow.user.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Sign in, token refresh and sign out")
public class AuthController {

    private final AuthService authService;
    private final SecurityProperties properties;
    private final Clock clock;

    public AuthController(AuthService authService, SecurityProperties properties, Clock clock) {
        this.authService = authService;
        this.properties = properties;
        this.clock = clock;
    }

    @PostMapping("/login")
    @SecurityRequirements
    @Operation(summary = "Sign in with email and password",
            description = "Returns a 15-minute access token and sets an HttpOnly, SameSite=Strict refresh-token cookie. "
                    + "Five consecutive failures lock the account for 15 minutes.")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        AuthService.Session session = authService.login(request, http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT));
        return withRefreshCookie(session);
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    @Operation(summary = "Exchange the refresh-token cookie for a new access token (rotates the refresh token)")
    public ResponseEntity<TokenResponse> refresh(@CookieValue(name = "${accessflow.security.refresh-cookie.name:af_refresh}",
                                                         required = false) String refreshToken,
                                                 HttpServletRequest http) {
        AuthService.Session session = authService.refresh(refreshToken, http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT));
        return withRefreshCookie(session);
    }

    @PostMapping("/logout")
    @SecurityRequirements
    @Operation(summary = "Sign out: revokes the refresh-token family and clears the cookie")
    public ResponseEntity<Void> logout(@CookieValue(name = "${accessflow.security.refresh-cookie.name:af_refresh}",
                                               required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
                .build();
    }

    @GetMapping("/me")
    @Operation(summary = "The signed-in user's profile")
    public UserResponse me(AuthenticatedUser user) {
        return authService.currentUser(user.id());
    }

    private ResponseEntity<TokenResponse> withRefreshCookie(AuthService.Session session) {
        Duration maxAge = Duration.between(Instant.now(clock), session.refreshExpiresAt());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(session.refreshToken(), maxAge).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(session.body());
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        SecurityProperties.RefreshCookie config = properties.refreshCookie();
        return ResponseCookie.from(config.name(), value)
                .httpOnly(true)
                .secure(config.secure())
                .sameSite("Strict")
                .path(config.path())
                .maxAge(maxAge)
                .build();
    }
}
