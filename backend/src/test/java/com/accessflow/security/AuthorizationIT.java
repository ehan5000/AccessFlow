package com.accessflow.security;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEventRepository;
import com.accessflow.audit.AuditQuery;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequest;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The role/endpoint matrix, enforced by the backend regardless of what the UI shows. Each row
 * is the HTTP status a role must receive; "2xx" means the call is allowed.
 */
class AuthorizationIT extends AbstractIntegrationTest {

    @Autowired
    private JwtEncoder jwtEncoder;
    @Autowired
    private AuditEventRepository auditEvents;

    private Map<Role, String> tokens;
    private User employee;

    @BeforeEach
    void users() {
        employee = data.user(Role.EMPLOYEE);
        tokens = Map.of(Role.EMPLOYEE, data.token(employee), Role.APPROVER, data.token(data.user(Role.APPROVER)),
                Role.ADMIN, data.token(data.user(Role.ADMIN)));
    }

    @ParameterizedTest(name = "{0} {1} as {2} -> {3}")
    @CsvSource({
            "GET,  /api/v1/audit-events,            EMPLOYEE, 403",
            "GET,  /api/v1/audit-events,            APPROVER, 403",
            "GET,  /api/v1/audit-events,            ADMIN,    2xx",
            "GET,  /api/v1/audit-events/export,     APPROVER, 403",
            "GET,  /api/v1/users,                   EMPLOYEE, 403",
            "GET,  /api/v1/users,                   APPROVER, 403",
            "GET,  /api/v1/users,                   ADMIN,    2xx",
            "POST, /api/v1/resources,               EMPLOYEE, 403",
            "POST, /api/v1/resources,               APPROVER, 403",
            "GET,  /api/v1/resources,               EMPLOYEE, 2xx",
            "GET,  /api/v1/catalog,                 EMPLOYEE, 2xx",
            "GET,  /api/v1/grants,                  EMPLOYEE, 2xx",
            "GET,  /api/v1/dashboard/summary,       EMPLOYEE, 2xx",
            "GET,  /api/v1/dashboard/utilization,   EMPLOYEE, 403",
            "GET,  /api/v1/dashboard/utilization,   APPROVER, 2xx",
            "GET,  /api/v1/access-requests?scope=REVIEW, EMPLOYEE, 403",
            "GET,  /api/v1/access-requests?scope=REVIEW, APPROVER, 2xx"})
    void roleMatrix(String method, String url, Role role, String expected) throws Exception {
        String body = method.equals("POST") ? "{}" : null;
        var builder = request(HttpMethod.valueOf(method), url).header("Authorization", "Bearer " + tokens.get(role));
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        int actual = mvc.perform(builder).andReturn().getResponse().getStatus();

        if (expected.equals("2xx")) {
            assertThat(actual).as("%s %s as %s", method, url, role).isBetween(200, 299);
        } else {
            assertThat(actual).as("%s %s as %s", method, url, role).isEqualTo(Integer.parseInt(expected));
        }
    }

    @Test
    void employeesCannotApproveEvenWhenTheyCallTheApiDirectly() throws Exception {
        User owner = data.user(Role.APPROVER);
        ProtectedResource resource = data.resource(owner);
        AccessRequest request = data.pendingRequest(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, null);

        mvc.perform(authPost("/api/v1/access-requests/" + request.getId() + "/approve", tokens.get(Role.EMPLOYEE), "{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void deniedCallsAreAudited() throws Exception {
        mvc.perform(authGet("/api/v1/audit-events", tokens.get(Role.EMPLOYEE))).andExpect(status().isForbidden());

        long denials = auditEvents.count(new AuditQuery(null, AuditAction.ACCESS_DENIED, null, employee.getId(), null,
                null, null, null).toSpecification());
        assertThat(denials).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/catalog", "/api/v1/grants", "/api/v1/dashboard/summary", "/api/v1/auth/me", "/api/v1/audit-events"})
    void everyProtectedEndpointRequiresAToken(String url) throws Exception {
        mvc.perform(get(url))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        Instant issued = Instant.now().minus(Duration.ofHours(1));
        String expired = sign(JwtClaimsSet.builder().issuer("accessflow").audience(List.of("accessflow-api"))
                .subject(employee.getId().toString()).issuedAt(issued).expiresAt(issued.plus(Duration.ofMinutes(15)))
                .claim("role", "ADMIN").claim("email", employee.getEmail()).claim("name", "x").build());

        mvc.perform(authGet("/api/v1/auth/me", expired)).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenForAnotherAudienceIsRejectedEvenWithAValidSignature() throws Exception {
        Instant now = Instant.now();
        String foreign = sign(JwtClaimsSet.builder().issuer("accessflow").audience(List.of("billing-api"))
                .subject(employee.getId().toString()).issuedAt(now).expiresAt(now.plusSeconds(600))
                .claim("role", "ADMIN").claim("email", employee.getEmail()).claim("name", "x").build());

        mvc.perform(authGet("/api/v1/users", foreign)).andExpect(status().isUnauthorized());
    }

    @Test
    void malformedBearerTokenIsRejected() throws Exception {
        mvc.perform(authGet("/api/v1/auth/me", "not.a.jwt")).andExpect(status().isUnauthorized());
    }

    @Test
    void apiResponsesCarrySecurityHeaders() throws Exception {
        mvc.perform(authGet("/api/v1/auth/me", tokens.get(Role.EMPLOYEE)).secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Strict-Transport-Security", "max-age=31536000 ; includeSubDomains"))
                .andExpect(header().exists("X-Request-Id"));
    }

    private String sign(JwtClaimsSet claims) {
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
