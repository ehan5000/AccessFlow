package com.accessflow.support;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.UnsupportedEncodingException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base class for integration tests: the full application context against a real PostgreSQL.
 *
 * <p>By default a PostgreSQL 17 container is started once per JVM with Testcontainers (singleton
 * container pattern) and Flyway applies the real migrations. On machines without Docker the same
 * tests can target an existing PostgreSQL by setting {@code ACCESSFLOW_TEST_DB_URL} (plus
 * {@code ACCESSFLOW_TEST_DB_USER} / {@code ACCESSFLOW_TEST_DB_PASSWORD}). Tests never depend on
 * pre-existing rows: each creates uniquely named data, so they are order-independent and repeatable.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestData.class)
public abstract class AbstractIntegrationTest {

    private static final String EXTERNAL_DB_URL = System.getenv("ACCESSFLOW_TEST_DB_URL");
    private static final PostgreSQLContainer POSTGRES;

    static {
        if (EXTERNAL_DB_URL == null || EXTERNAL_DB_URL.isBlank()) {
            POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
                    .withDatabaseName("accessflow")
                    .withUsername("accessflow")
                    .withPassword("accessflow");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> EXTERNAL_DB_URL);
            registry.add("spring.datasource.username", () -> envOr("ACCESSFLOW_TEST_DB_USER", "accessflow"));
            registry.add("spring.datasource.password", () -> envOr("ACCESSFLOW_TEST_DB_PASSWORD", "accessflow"));
        }
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected TestData data;

    protected static MockHttpServletRequestBuilder authGet(String url, String token) {
        return get(url).header("Authorization", "Bearer " + token);
    }

    protected static MockHttpServletRequestBuilder authPost(String url, String token, String json) {
        return post(url).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(json);
    }

    protected static <T> T json(MvcResult result, String path) {
        try {
            return JsonPath.read(result.getResponse().getContentAsString(), path);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
