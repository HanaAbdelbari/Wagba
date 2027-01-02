package com.wagba.simulator.merchant;

import com.wagba.simulator.security.SecretCipher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** The only place that encrypts and decrypts a webhook secret. */
@Component
@RequiredArgsConstructor
public class MerchantSecrets {

    private final SecretCipher cipher;

    public String encryptWebhookSecret(UUID merchantId, String secret) {
        return cipher.encrypt(secret, merchantId.toString());
    }

    /** Throws IllegalStateException when the value cannot be decrypted (a changed key, or a copied value). */
    public String webhookSecretOf(Merchant merchant) {
        return cipher.decrypt(merchant.getWebhookSecretEncrypted(), merchant.getId().toString());
    }
}