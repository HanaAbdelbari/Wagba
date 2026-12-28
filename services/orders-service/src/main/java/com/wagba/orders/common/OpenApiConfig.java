package com.wagba.orders.common;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    public static final String BEARER = "bearer-jwt";

    @Bean
    public OpenAPI ordersServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Wagba Orders Service API")
                        .version("v1")
                        .description("Placing orders, following them, cancelling them, and the restaurant side "
                                + "(accept, reject, prepare, complete). Money is always in minor units: 15000 = 150.00."))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}