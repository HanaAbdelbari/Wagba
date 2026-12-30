package com.wagba.simulator.security;

import java.util.Optional;

@FunctionalInterface
public interface ApiKeyVerifier {

    /** The name of whoever owns the key, or empty when the key is not valid. Never throws for a bad key. */
    Optional<String> verify(String providedKey);
}