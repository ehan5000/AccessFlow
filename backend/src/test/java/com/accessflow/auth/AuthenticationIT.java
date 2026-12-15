package com.accessflow.auth;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEventRepository;
import com.accessflow.audit.AuditQuery;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.support.TestData;
import com.accessflow.user.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthenticationIT extends AbstractIntegrationTest {

    @Autowired
    private AuditEventRepository auditEvents;

    private MvcResult login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))).andReturn();
    }

    private static Cookie refreshCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie("af_refresh");
        assertThat(cookie).as("refresh cookie").isNotNull();
        return cookie;
    }

    private long auditCount(User user, AuditAction action) {
        return auditEvents.count(new AuditQuery(null, action, null, user.getId(), null, null, null, null).toSpecification());
    }

    @Test
    void loginReturnsShortLivedAccessTokenAndHardenedRefreshCookie() throws Exception {
        User user = data.user(Role.EMPLOYEE);

        MvcResult result = login(user.getEmail().toUpperCase(), TestData.PASSWORD);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) json(result, "$.expiresIn")).isBetween(890, 900);
        assertThat((String) json(result, "$.user.email")).isEqualTo(user.getEmail());
        assertThat(result.getResponse().getContentAsString()).doesNotContain("passwordHash").doesNotContain("af_refresh");
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth");
        assertThat(result.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");

        String token = json(result, "$.accessToken");
        mvc.perform(authGet("/api/v1/auth/me", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.lastLoginAt").isNotEmpty());
        assertThat(auditCount(user, AuditAction.LOGIN_SUCCEEDED)).isEqualTo(1);
    }

    @Test
    void wrongPasswordAndUnknownAccountAreIndistinguishable() throws Exception {
        User user = data.user(Role.EMPLOYEE);

        MvcResult wrongPassword = login(user.getEmail(), "not-the-password");
        MvcResult unknownAccount = login(TestData.unique("ghost") + "@it.test", "not-the-password");

        assertThat(wrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknownAccount.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) json(wrongPassword, "$.detail")).isEqualTo(json(unknownAccount, "$.detail"));
        assertThat((String) json(wrongPassword, "$.code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat(wrongPassword.getResponse().getCookie("af_refresh")).isNull();
        assertThat(auditCount(user, AuditAction.LOGIN_FAILED)).isEqualTo(1);
    }

    @Test
    void fiveFailuresLockTheAccountEvenAgainstTheCorrectPassword() throws Exception {
        User user = data.user(Role.EMPLOYEE);
        for (int i = 0; i < 5; i++) {
            assertThat(login(user.getEmail(), "guess-" + i).getResponse().getStatus()).isEqualTo(401);
        }

        MvcResult locked = login(user.getEmail(), TestData.PASSWORD);

        assertThat(locked.getResponse().getStatus()).isEqualTo(423);
        assertThat((String) json(locked, "$.code")).isEqualTo("ACCOUNT_LOCKED");
        assertThat(auditCount(user, AuditAction.ACCOUNT_LOCKED)).isEqualTo(1);
    }

    @Test
    void refreshRotatesTheTokenAndReuseRevokesTheWholeSession() throws Exception {
        User user = data.user(Role.EMPLOYEE);
        Cookie original = refreshCookie(login(user.getEmail(), TestData.PASSWORD));

        MvcResult refreshed = mvc.perform(post("/api/v1/auth/refresh").cookie(original)).andReturn();
        assertThat(refreshed.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) json(refreshed, "$.accessToken")).isNotBlank();
        Cookie rotated = refreshCookie(refreshed);
        assertThat(rotated.getValue()).isNotEqualTo(original.getValue());

        // An attacker replays the original (already used) token: rejected, and the family is revoked...
        mvc.perform(post("/api/v1/auth/refresh").cookie(original))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        // ...so the legitimate user's newer token stops working too.
        mvc.perform(post("/api/v1/auth/refresh").cookie(rotated)).andExpect(status().isUnauthorized());
        assertThat(auditCount(user, AuditAction.REFRESH_TOKEN_REUSE_DETECTED)).isEqualTo(1);
    }

    @Test
    void logoutRevokesTheRefreshTokenAndClearsTheCookie() throws Exception {
        User user = data.user(Role.EMPLOYEE);
        Cookie cookie = refreshCookie(login(user.getEmail(), TestData.PASSWORD));

        mvc.perform(post("/api/v1/auth/logout").cookie(cookie))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));

        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        assertThat(auditCount(user, AuditAction.LOGOUT)).isEqualTo(1);
    }

    @Test
    void refreshWithoutCookieIsUnauthorized() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh")).andExpect(status().isUnauthorized());
    }

    @Test
    void disablingAUserEndsTheirSessions() throws Exception {
        User admin = data.user(Role.ADMIN);
        User user = data.user(Role.EMPLOYEE);
        Cookie cookie = refreshCookie(login(user.getEmail(), TestData.PASSWORD));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/v1/users/" + user.getId() + "/status")
                        .header("Authorization", "Bearer " + data.token(admin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        assertThat(login(user.getEmail(), TestData.PASSWORD).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void loginValidatesItsInput() throws Exception {
        MvcResult result = login("not-an-email", "");
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) json(result, "$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(result.getResponse().getContentAsString()).contains("\"field\":\"email\"", "\"field\":\"password\"");
    }
}
