package com.wagba.simulator.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyFilterTest {

    private static final String KEY = "a-long-enough-test-key-123456";

    private final ApiKeyFilter filter =
            new ApiKeyFilter("X-Api-Key", new StaticApiKeyVerifier("merchant-1", KEY), "MERCHANT");

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /** Runs the filter and returns what it left in the security context. */
    private Authentication run(String header, String value) throws Exception {
        SecurityContextHolder.clearContext();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/gateway/v1/payment-intents");
        if (value != null) {
            request.addHeader(header, value);
        }
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).isNotNull(); // the filter never blocks: authorization decides
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    void theRightKey_authenticatesTheOwner_withTheAuthority() throws Exception {
        Authentication auth = run("X-Api-Key", KEY);

        assertThat(auth).isNotNull();
        assertThat(auth.isAuthenticated()).isTrue();
        assertThat(auth.getName()).isEqualTo("merchant-1");
        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("MERCHANT");
    }

    @Test
    void aWrongKey_leavesTheRequestAnonymous() throws Exception {
        assertThat(run("X-Api-Key", KEY + "x")).isNull();
        assertThat(run("X-Api-Key", "")).isNull();
    }

    @Test
    void noHeader_leavesTheRequestAnonymous() throws Exception {
        assertThat(run("X-Api-Key", null)).isNull();
    }

    @Test
    void theKeyCountsOnlyInItsOwnHeader() throws Exception {
        assertThat(run("X-Developer-Key", KEY)).isNull();
        assertThat(run("Authorization", "Bearer " + KEY)).isNull();
        assertThat(run("Authorization", KEY)).isNull();
    }
}