package com.accessflow;

import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cross-cutting API behaviour: error envelope, documentation, health and pagination. */
class ApiContractIT extends AbstractIntegrationTest {

    @Test
    void malformedJsonYieldsAProblemResponseWithoutInternals() throws Exception {
        mvc.perform(authPost("/api/v1/access-requests", data.token(data.user(Role.EMPLOYEE)), "{\"resourceId\": oops"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(content().string(not(containsString("Exception"))))
                .andExpect(content().string(not(containsString("jackson"))));
    }

    @Test
    void invalidPathParameterIsABadRequest() throws Exception {
        mvc.perform(authGet("/api/v1/resources/not-a-uuid", data.token(data.user(Role.EMPLOYEE))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'id'."));
    }

    @Test
    void unknownEntityIsNotFound() throws Exception {
        mvc.perform(authGet("/api/v1/resources/01900000-0000-7000-8000-000000000000", data.token(data.user(Role.EMPLOYEE))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void requestIdIsEchoedForCorrelation() throws Exception {
        mvc.perform(get("/actuator/health").header("X-Request-Id", "trace-12345678"))
                .andExpect(header().string("X-Request-Id", "trace-12345678"));
        // header injection attempts are replaced, not echoed
        mvc.perform(get("/actuator/health").header("X-Request-Id", "bad\r\nSet-Cookie: x=y"))
                .andExpect(header().string("X-Request-Id", not(containsString("Set-Cookie"))));
    }

    @Test
    void healthProbesArePublicAndRevealNoDetails() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void paginationEnvelopeIsStableAndPageSizeIsCapped() throws Exception {
        mvc.perform(authGet("/api/v1/resources?size=1000", data.token(data.user(Role.EMPLOYEE))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.totalPages").isNumber())
                .andExpect(jsonPath("$.pageable").doesNotExist());
    }

    @Test
    void openApiDocumentDescribesEveryEndpointWithBearerAuth() throws Exception {
        MvcResult result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();

        Map<String, Map<String, Object>> paths = json(result, "$.paths");
        long operations = paths.values().stream().mapToLong(Map::size).sum();
        assertThat(paths).containsKeys("/api/v1/auth/login", "/api/v1/access-requests/{id}/approve",
                "/api/v1/grants/{id}/revoke", "/api/v1/audit-events", "/api/v1/dashboard/summary");
        assertThat(operations).isGreaterThanOrEqualTo(30);
        assertThat((String) json(result, "$.components.securitySchemes.bearerAuth.scheme")).isEqualTo("bearer");
        // the authenticated principal is injected server-side and must not appear as a client parameter
        assertThat(result.getResponse().getContentAsString()).doesNotContain("AuthenticatedUser");
        System.out.printf("OpenAPI: %d paths, %d operations%n", paths.size(), operations);
    }

    @Test
    void swaggerUiIsServed() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void unknownRoutesAreDenied() throws Exception {
        mvc.perform(post("/internal/admin")).andExpect(status().isUnauthorized());
    }
}
