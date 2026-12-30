package com.wagba.simulator.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;

/**
 * Three chains, each for its own paths, so no key opens more than it should:
 *   /gateway/**   the payment API, needs the merchant key
 *   /simulator/** the test controls, need the developer key
 *   anything else is closed, except the health check
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SimulatorProperties.class)
public class SecurityConfig {

    public static final String MERCHANT_HEADER = "X-Api-Key";
    public static final String DEVELOPER_HEADER = "X-Developer-Key";
    static final String MERCHANT_AUTHORITY = "MERCHANT";
    static final String DEVELOPER_AUTHORITY = "DEVELOPER";

    @Bean
    @Order(1)
    public SecurityFilterChain merchantChain(HttpSecurity http, SimulatorProperties props) throws Exception {
        ApiKeyVerifier verifier = new StaticApiKeyVerifier(props.merchant().id().toString(), props.merchant().apiKey());
        http
                .securityMatcher("/gateway/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ApiKeyFilter(MERCHANT_HEADER, verifier, MERCHANT_AUTHORITY),
                        UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(MERCHANT_AUTHORITY))
                .exceptionHandling(ex -> problems(ex, "A valid merchant API key is required in the " + MERCHANT_HEADER + " header"));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain developerChain(HttpSecurity http, SimulatorProperties props) throws Exception {
        ApiKeyVerifier verifier = new StaticApiKeyVerifier("developer", props.developerKey());
        http
                .securityMatcher("/simulator/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ApiKeyFilter(DEVELOPER_HEADER, verifier, DEVELOPER_AUTHORITY),
                        UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority(DEVELOPER_AUTHORITY))
                .exceptionHandling(ex -> problems(ex, "A valid developer key is required in the " + DEVELOPER_HEADER + " header"));
        return http.build();
    }

    @Bean
    @Order(3)
    public SecurityFilterChain closedChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .anyRequest().denyAll())
                .exceptionHandling(ex -> problems(ex, "This address is not available"));
        return http.build();
    }

    private static void problems(org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer<HttpSecurity> ex,
                                 String unauthorizedDetail) {
        ex.authenticationEntryPoint((req, res, e) -> writeProblem(res, 401, "Unauthorized", unauthorizedDetail))
                .accessDeniedHandler((req, res, e) -> writeProblem(res, 403, "Forbidden",
                        "You do not have permission to perform this action"));
    }

    private static void writeProblem(HttpServletResponse res, int status, String title, String detail) throws IOException {
        res.setStatus(status);
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + title
                + "\",\"status\":" + status + ",\"detail\":\"" + detail + "\"}");
    }
}