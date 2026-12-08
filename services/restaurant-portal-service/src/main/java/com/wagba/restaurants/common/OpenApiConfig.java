package com.wagba.restaurants.common;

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
    public static final String INTERNAL_KEY = "internal-key";

    @Bean
    public OpenAPI restaurantPortalOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Wagba Restaurant Portal API")
                        .version("v1")
                        .description("Restaurants, menus, option groups and price quotes."))
                .components(new Components()
                        .addSecuritySchemes(BEARER, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"))
                        .addSecuritySchemes(INTERNAL_KEY, new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER)
                                .name("X-Internal-Key")))
                // user endpoints use the token by default; the internal quote overrides this below
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}