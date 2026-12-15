package com.accessflow.audit;

import com.accessflow.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.event.EventListener;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Records every authorization denial made by Spring Security (URL rules and {@code @PreAuthorize}).
 * Anonymous denials are not recorded here: they surface as 401 responses, not privilege probes.
 */
@Component
class AuthorizationAuditListener {

    private final AuditService auditService;

    AuthorizationAuditListener(AuditService auditService) {
        this.auditService = auditService;
    }

    @EventListener
    void onAuthorizationDenied(AuthorizationDeniedEvent<?> event) {
        Authentication authentication = event.getAuthentication().get();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            return;
        }
        AuthenticatedUser user = AuthenticatedUser.fromJwt(jwtAuthentication.getToken());
        auditService.recordIndependently(AuditEntry.of(AuditAction.ACCESS_DENIED)
                .failure()
                .actor(user.id(), user.email())
                .summary(user.email() + " (" + user.role() + ") was denied " + describe(event.getSource())));
    }

    /** Describes the denied target as the HTTP call, for both URL-rule and method-security denials. */
    private static String describe(Object source) {
        HttpServletRequest request = source instanceof HttpServletRequest direct ? direct : currentRequest();
        if (request != null) {
            return request.getMethod() + " " + request.getRequestURI();
        }
        String text = String.valueOf(source);
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest() : null;
    }
}
