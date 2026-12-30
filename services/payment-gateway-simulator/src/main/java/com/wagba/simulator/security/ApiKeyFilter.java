package com.wagba.simulator.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Authenticates a call by the key in one header. It never rejects anything itself: with a valid key it marks
 * the request as authenticated, otherwise it leaves it anonymous and the authorization rules answer 401.
 */
public class ApiKeyFilter extends OncePerRequestFilter {

    private final String header;
    private final ApiKeyVerifier verifier;
    private final String authority;

    public ApiKeyFilter(String header, ApiKeyVerifier verifier, String authority) {
        this.header = header;
        this.verifier = verifier;
        this.authority = authority;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String provided = request.getHeader(header);
        if (provided != null) {
            verifier.verify(provided).ifPresent(principal -> {
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        principal, null, List.of(new SimpleGrantedAuthority(authority))));
                SecurityContextHolder.setContext(context);
            });
        }
        chain.doFilter(request, response);
    }
}