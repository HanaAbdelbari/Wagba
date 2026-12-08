package com.wagba.restaurants.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(InternalApiProperties.class)
public class SecurityConfig {

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role");
        authorities.setAuthorityPrefix("ROLE_");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    /**
     * Service-to-service endpoints (Orders asking for a quote). Authenticated by a shared key, no user token.
     * This chain only matches /internal/**, so the key opens nothing else, and a user's JWT opens nothing here.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain internalFilterChain(HttpSecurity http, InternalApiProperties props) throws Exception {
        String key = props.apiKey();
        if (key == null || key.length() < 16) {
            throw new IllegalStateException("wagba.internal.api-key must be at least 16 characters long");
        }

        http
                .securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalApiKeyFilter(key), UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(InternalApiKeyFilter.AUTHORITY))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> writeProblem(res, 401,
                                "Unauthorized", "A valid internal service key is required"))
                        .accessDeniedHandler((req, res, e) -> writeProblem(res, 403,
                                "Forbidden", "You do not have permission to perform this action")));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationConverter converter) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        // owner endpoints: RestaurantUser only. Ownership of the specific restaurant is checked in the service.
                        .requestMatchers(HttpMethod.POST, "/restaurants").hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.GET, "/restaurants/mine").hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.PATCH, "/restaurants/*").hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.PUT, "/restaurants/*/working-hours", "/restaurants/*/availability")
                        .hasRole("RestaurantUser")
                        // menu management
                        .requestMatchers(HttpMethod.POST, "/restaurants/*/categories", "/restaurants/*/items")
                        .hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.PATCH, "/categories/*", "/items/*").hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.DELETE, "/categories/*", "/items/*").hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.PUT, "/items/*/availability").hasRole("RestaurantUser")
                        // option groups and options
                        .requestMatchers(HttpMethod.POST, "/items/*/option-groups", "/option-groups/*/options")
                        .hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.PATCH, "/option-groups/*", "/options/*").hasRole("RestaurantUser")
                        .requestMatchers(HttpMethod.DELETE, "/option-groups/*", "/options/*").hasRole("RestaurantUser")
                        // public browsing
                        .requestMatchers(HttpMethod.GET, "/restaurants", "/restaurants/*", "/restaurants/*/menu", "/items/*")
                        .permitAll()
                        .requestMatchers("/admin/**").hasRole("SuperAdmin")
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint((req, res, ex) -> writeProblem(res, 401,
                                "Unauthorized", "Authentication is required or the token is invalid"))
                        .accessDeniedHandler((req, res, ex) -> writeProblem(res, 403,
                                "Forbidden", "You do not have permission to perform this action"))
                );
        return http.build();
    }

    private static void writeProblem(HttpServletResponse res, int status,
                                     String title, String detail) throws IOException {
        res.setStatus(status);
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title
                + "\",\"status\":" + status + ",\"detail\":\"" + detail + "\"}");
    }
}