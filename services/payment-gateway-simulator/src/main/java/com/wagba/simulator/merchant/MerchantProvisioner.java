package com.wagba.simulator.merchant;

import com.wagba.simulator.security.ApiKeyHasher;
import com.wagba.simulator.security.SimulatorProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps the development merchant of the configuration in the database. Safe to run again and again. */
//يعني أول ما الـ Simulator يشتغل، إحنا عايزين نضمن إن عندنا Merchant وهو ال payment service جاهز يقدر يستخدم الـ Payment Gateway
@Service
@RequiredArgsConstructor
public class MerchantProvisioner {

    private final MerchantRepository merchants;
    private final MerchantSecrets secrets;
    private final SimulatorProperties props;

    @Transactional
    public Merchant ensureConfiguredMerchant() {
        SimulatorProperties.Merchant config = props.merchant();
        String keyHash = ApiKeyHasher.sha256Hex(config.apiKey());

        // two merchants cannot share a key: the unique constraint would refuse it, this says why
        merchants.findByApiKeyHash(keyHash).ifPresent(owner -> {
            if (!owner.getId().equals(config.id())) {
                throw new IllegalStateException(
                        "Another merchant already uses the API key of the configured merchant");
            }
        });

        Merchant merchant = merchants.findById(config.id()).orElseGet(() -> {
            Merchant created = new Merchant();
            created.setId(config.id());
            return created;
        });
        merchant.setName(config.name());
        merchant.setApiKeyHash(keyHash);
        merchant.setWebhookUrl(config.webhookUrl());
        merchant.setActive(true);
        // the secret is encrypted again only when it changed, or when it cannot be read with the current key
        if (!storedSecretIs(merchant, config.webhookSecret())) {
            merchant.setWebhookSecretEncrypted(secrets.encryptWebhookSecret(config.id(), config.webhookSecret()));
        }
        return merchants.saveAndFlush(merchant);
    }

    private boolean storedSecretIs(Merchant merchant, String expected) {
        if (merchant.getWebhookSecretEncrypted() == null) {
            return false;
        }
        try {
            return secrets.webhookSecretOf(merchant).equals(expected);
        } catch (IllegalStateException e) {
            return false;
        }
    }
}