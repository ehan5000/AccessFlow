package com.accessflow;

import com.accessflow.resource.ProtectedResource;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.support.TestData;
import com.accessflow.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Administrator operations on resources and users. */
class AdministrationIT extends AbstractIntegrationTest {

    private User admin;
    private String adminToken;
    private User approver;

    @BeforeEach
    void setUp() {
        admin = data.user(Role.ADMIN);
        adminToken = data.token(admin);
        approver = data.user(Role.APPROVER);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String resourceJson(String name, String sensitivity, String maxDays, String ownerId, String version) {
        return """
                {"name":"%s","type":"DATABASE","description":"Reporting replica for analytics","sensitivity":"%s",
                 "ownerId":"%s","maxGrantDays":%s,"version":%s}""".formatted(name, sensitivity, ownerId, maxDays, version);
    }

    @Test
    void createAndUpdateAResourceWithOptimisticLocking() throws Exception {
        String name = TestData.unique("Replica");
        var created = mvc.perform(json(post("/api/v1/resources"), resourceJson(name, "HIGH", "30", approver.getId().toString(), "null")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.owner.id").value(approver.getId().toString()))
                .andExpect(jsonPath("$.version").value(0))
                .andReturn();
        String id = json(created, "$.id");

        mvc.perform(json(put("/api/v1/resources/" + id), resourceJson(name, "CRITICAL", "7", approver.getId().toString(), "0")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sensitivity").value("CRITICAL"))
                .andExpect(jsonPath("$.version").value(1));
        // a second admin still holding version 0 cannot overwrite the change
        mvc.perform(json(put("/api/v1/resources/" + id), resourceJson(name, "LOW", "null", approver.getId().toString(), "0")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void resourceValidationAndPolicy() throws Exception {
        mvc.perform(json(post("/api/v1/resources"), resourceJson(TestData.unique("Vault"), "CRITICAL", "null",
                        approver.getId().toString(), "null")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("POLICY_VIOLATION"));
        mvc.perform(json(post("/api/v1/resources"), resourceJson("x", "LOW", "400", approver.getId().toString(), "null")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder("name", "maxGrantDays")));
    }

    @Test
    void resourceNamesAreUniqueIgnoringCase() throws Exception {
        ProtectedResource existing = data.resource(approver);

        mvc.perform(json(post("/api/v1/resources"), resourceJson(existing.getName().toUpperCase(), "LOW", "null",
                        approver.getId().toString(), "null")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_NAME_TAKEN"));
    }

    @Test
    void resourceOwnerMustBeAnApprover() throws Exception {
        User employee = data.user(Role.EMPLOYEE);

        mvc.perform(json(post("/api/v1/resources"), resourceJson(TestData.unique("Wiki"), "LOW", "null",
                        employee.getId().toString(), "null")))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void createUserEnforcesPasswordPolicyAndUniqueEmail() throws Exception {
        String email = TestData.unique("new.hire") + "@it.test";
        String weak = """
                {"email":"%s","fullName":"New Hire","role":"EMPLOYEE","department":"Sales","password":"password"}""".formatted(email);
        mvc.perform(json(post("/api/v1/users"), weak))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"));

        String strong = weak.replace("\"password\"}", "\"Sufficiently-Long-9\"}");
        mvc.perform(json(post("/api/v1/users"), strong))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(json(post("/api/v1/users"), strong.replace(email, email.toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    }

    @Test
    void roleChangeTakesEffectAndAdminsCannotDemoteThemselves() throws Exception {
        User employee = data.user(Role.EMPLOYEE);

        mvc.perform(json(patch("/api/v1/users/" + employee.getId() + "/role"), "{\"role\":\"APPROVER\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("APPROVER"));
        mvc.perform(json(patch("/api/v1/users/" + admin.getId() + "/role"), "{\"role\":\"EMPLOYEE\"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(json(patch("/api/v1/users/" + admin.getId() + "/status"), "{\"enabled\":false}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(authGet("/api/v1/audit-events?action=USER_ROLE_CHANGED&search=" + employee.getEmail(), adminToken))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].beforeState").value(org.hamcrest.Matchers.containsString("EMPLOYEE")))
                .andExpect(jsonPath("$.content[0].afterState").value(org.hamcrest.Matchers.containsString("APPROVER")));
    }

    @Test
    void userSearchFiltersByRole() throws Exception {
        mvc.perform(authGet("/api/v1/users?role=APPROVER&search=" + approver.getEmail(), adminToken))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(authGet("/api/v1/users?role=ADMIN&search=" + approver.getEmail(), adminToken))
                .andExpect(jsonPath("$.totalElements").value(0));
    }
}
