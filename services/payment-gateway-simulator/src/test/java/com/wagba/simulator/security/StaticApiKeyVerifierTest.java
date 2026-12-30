package com.wagba.simulator.security;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class StaticApiKeyVerifierTest {

    private static final String KEY = "a-long-enough-test-key-123456";

    private final StaticApiKeyVerifier verifier = new StaticApiKeyVerifier("merchant-1", KEY);

    @Test
    void theRightKey_identifiesItsOwner() {
        assertThat(verifier.verify(KEY)).isEqualTo(Optional.of("merchant-1"));
    }

    @Test
    void anyOtherKey_isRefused_withoutAnError() {
        for (String wrong : new String[]{null, "", " ", "short", KEY + "x", KEY.substring(1), KEY.toUpperCase(),
                " " + KEY, KEY + " ", "x".repeat(10_000)}) {
            assertThat(verifier.verify(wrong)).as("key '%s'", wrong == null ? "null" : wrong.length() > 40 ? "very long" : wrong)
                    .isEmpty();
        }
    }
}