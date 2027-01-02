package com.wagba.simulator.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiKeyHasherTest {

    @Test
    void itIsSha256_inLowercaseHex() {
        // the standard test vector of SHA-256
        assertThat(ApiKeyHasher.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void theHash_hasTheShapeTheDatabaseAccepts() {
        assertThat(ApiKeyHasher.sha256Hex("dev-merchant-key-change-me-0123456789")).matches("[0-9a-f]{64}");
        assertThat(ApiKeyHasher.sha256Hex("")).matches("[0-9a-f]{64}");
    }

    @Test
    void differentKeys_giveDifferentHashes_andTheSameKeyAlwaysTheSame() {
        assertThat(ApiKeyHasher.sha256Hex("key-one-0123456789")).isEqualTo(ApiKeyHasher.sha256Hex("key-one-0123456789"));
        assertThat(ApiKeyHasher.sha256Hex("key-one-0123456789")).isNotEqualTo(ApiKeyHasher.sha256Hex("key-two-0123456789"));
        assertThat(ApiKeyHasher.sha256Hex("key")).isNotEqualTo(ApiKeyHasher.sha256Hex("KEY"));
    }
}