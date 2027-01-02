package com.wagba.simulator.security;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretCipherTest {

    private static final String PASSPHRASE = "a-long-enough-encryption-key-123";
    private static final String MERCHANT = "5f0c7a52-8a43-4b8e-9e0b-2b7b6d1f0a01";

    private final SecretCipher cipher = new SecretCipher(PASSPHRASE);

    @Test
    void aSecret_isEncrypted_andDecryptedBack() {
        String stored = cipher.encrypt("whsec-0123456789", MERCHANT);

        assertThat(cipher.decrypt(stored, MERCHANT)).isEqualTo("whsec-0123456789");
    }

    @Test
    void unicodeAndLongSecrets_work() {
        for (String secret : new String[]{"سر الويب هوك ١٢٣٤٥٦", "x".repeat(500), "a"}) {
            assertThat(cipher.decrypt(cipher.encrypt(secret, MERCHANT), MERCHANT)).isEqualTo(secret);
        }
    }

    @Test
    void everyEncryption_isDifferent_evenForTheSameSecret() {
        String first = cipher.encrypt("same-secret-123456", MERCHANT);
        String second = cipher.encrypt("same-secret-123456", MERCHANT);

        assertThat(first).isNotEqualTo(second);
        assertThat(cipher.decrypt(first, MERCHANT)).isEqualTo(cipher.decrypt(second, MERCHANT));
    }

    @Test
    void theStoredValue_hasAVersionPrefix_andDoesNotContainTheSecret() {
        String stored = cipher.encrypt("whsec-0123456789", MERCHANT);

        assertThat(stored).startsWith("v1:").doesNotContain("whsec-0123456789");
    }

    @Test
    void aSecretOfOneMerchant_cannotBeReadForAnother() {
        String stored = cipher.encrypt("whsec-0123456789", MERCHANT);

        assertThatThrownBy(() -> cipher.decrypt(stored, "another-merchant-id"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be decrypted");
    }

    @Test
    void aDifferentKey_cannotDecrypt() {
        String stored = cipher.encrypt("whsec-0123456789", MERCHANT);

        assertThatThrownBy(() -> new SecretCipher("another-encryption-key-4567").decrypt(stored, MERCHANT))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aValueThatWasChanged_isRefused() {
        String stored = cipher.encrypt("whsec-0123456789", MERCHANT);
        byte[] bytes = Base64.getDecoder().decode(stored.substring(3));
        bytes[bytes.length - 1] ^= 1; // flip one bit of the authentication tag
        String tampered = "v1:" + Base64.getEncoder().encodeToString(bytes);

        assertThatThrownBy(() -> cipher.decrypt(tampered, MERCHANT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void garbage_isRefused_withoutAnythingElseEscaping() {
        for (String bad : new String[]{null, "", "plain-text", "v1:", "v1:!!!not-base64!!!", "v1:AAAA", "v2:AAAAAAAAAAAAAAAAAAAA"}) {
            assertThatThrownBy(() -> cipher.decrypt(bad, MERCHANT))
                    .as("value '%s'", bad).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void aShortOrMissingPassphrase_isRefusedAtStartup() {
        assertThatThrownBy(() -> new SecretCipher("short")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("encryption-key");
        assertThatThrownBy(() -> new SecretCipher(null)).isInstanceOf(IllegalStateException.class);
    }
}