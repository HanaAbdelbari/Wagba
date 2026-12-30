package com.wagba.simulator.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;

/** One known key. Only its hash is kept, and keys are compared in constant time. */
public final class StaticApiKeyVerifier implements ApiKeyVerifier {

    private final String principal;
    private final byte[] expectedDigest;

    public StaticApiKeyVerifier(String principal, String expectedKey) {
        this.principal = principal;
        this.expectedDigest = sha256(expectedKey);
    }

    @Override
    public Optional<String> verify(String providedKey) {
        if (providedKey == null) {
            return Optional.empty();
        }
        // both sides are hashed first, so the comparison always runs over 32 bytes, whatever the key length
        return MessageDigest.isEqual(expectedDigest, sha256(providedKey)) ? Optional.of(principal) : Optional.empty();
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}