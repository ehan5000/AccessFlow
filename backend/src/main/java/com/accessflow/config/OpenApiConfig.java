package com.accessflow.config;

import com.accessflow.security.AuthenticatedUser;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    static {
        // Injected from the security context, never supplied by the client.
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(AuthenticatedUser.class);
    }

    @Bean
    OpenAPI accessFlowOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("AccessFlow API")
                        .version("v1")
                        .description("""
                                Enterprise access management: protected resources, access request approval \
                                workflows, time-bound permission grants and an append-only security audit log.

                                Authenticate with `POST /api/v1/auth/login`, then click **Authorize** and paste \
                                the `accessToken`. Errors use RFC 9457 `application/problem+json` with a stable `code`.""")
                        .license(new License().name("MIT")))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
