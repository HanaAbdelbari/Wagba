package com.wagba.simulator.merchant;

import com.wagba.simulator.IntegrationTestBase;
import com.wagba.simulator.security.ApiKeyHasher;
import com.wagba.simulator.security.SecretCipher;
import com.wagba.simulator.security.SimulatorProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MerchantProvisionerIntegrationTest extends IntegrationTestBase {

    private static final String PLAIN_SECRET = "test-webhook-secret-0123456789";

    @Autowired
    MerchantRepository merchants;
    @Autowired
    MerchantSecrets secrets;
    @Autowired
    PlatformTransactionManager txManager;

    private String column(String name) {
        return jdbc.queryForObject("SELECT " + name + " FROM merchants WHERE id = ?", String.class, merchantId());
    }

    private Timestamp updatedAt() {
        return jdbc.queryForObject("SELECT updated_at FROM merchants WHERE id = ?", Timestamp.class, merchantId());
    }

    @Test
    void theConfiguredMerchant_isStored_withAHashedKeyAndAnEncryptedSecret() {
        assertThat(count("SELECT count(*) FROM merchants")).isEqualTo(1);

        Merchant m = merchants.findById(merchantId()).orElseThrow();
        assertThat(m.getName()).isEqualTo(props.merchant().name());
        assertThat(m.getWebhookUrl()).isEqualTo(props.merchant().webhookUrl());
        assertThat(m.isActive()).isTrue();

        // the key is only there as a hash, and the hash finds the merchant
        assertThat(m.getApiKeyHash()).isEqualTo(ApiKeyHasher.sha256Hex(MERCHANT_KEY));
        assertThat(merchants.findByApiKeyHash(ApiKeyHasher.sha256Hex(MERCHANT_KEY))).isPresent();
        assertThat(column("api_key_hash")).doesNotContain(MERCHANT_KEY);

        // the secret is encrypted in the table, and readable again through MerchantSecrets
        assertThat(column("webhook_secret_encrypted")).startsWith("v1:").doesNotContain(PLAIN_SECRET);
        assertThat(secrets.webhookSecretOf(m)).isEqualTo(PLAIN_SECRET);
    }

    @Test
    void runningItAgain_changesNothing() {
        String secretBefore = column("webhook_secret_encrypted");
        Timestamp updatedBefore = updatedAt();

        provisioner.ensureConfiguredMerchant();
        provisioner.ensureConfiguredMerchant();

        assertThat(count("SELECT count(*) FROM merchants")).isEqualTo(1);
        assertThat(column("webhook_secret_encrypted")).isEqualTo(secretBefore); // not encrypted again
        assertThat(updatedAt()).isEqualTo(updatedBefore);                       // not even touched
    }

    @Test
    void aChangedConfiguration_isAppliedAtTheNextStartup() {
        SimulatorProperties.Merchant old = props.merchant();
        SimulatorProperties changed = new SimulatorProperties(new SimulatorProperties.Merchant(
                old.id(), "Renamed merchant", old.apiKey(), "https://payments.example.com/new-hook",
                "a-brand-new-webhook-secret-0123"), "test-developer-key-0123456789");
        MerchantProvisioner restarted = new MerchantProvisioner(merchants, secrets, changed);

        new TransactionTemplate(txManager).execute(status -> restarted.ensureConfiguredMerchant());

        Merchant m = merchants.findById(merchantId()).orElseThrow();
        assertThat(m.getName()).isEqualTo("Renamed merchant");
        assertThat(m.getWebhookUrl()).isEqualTo("https://payments.example.com/new-hook");
        assertThat(secrets.webhookSecretOf(m)).isEqualTo("a-brand-new-webhook-secret-0123");
        assertThat(count("SELECT count(*) FROM merchants")).isEqualTo(1);
    }

    @Test
    void aMerchantThatWasRemoved_isCreatedAgain() {
        jdbc.execute("TRUNCATE merchants CASCADE");
        assertThat(count("SELECT count(*) FROM merchants")).isZero();

        provisioner.ensureConfiguredMerchant();

        assertThat(count("SELECT count(*) FROM merchants WHERE id = '" + merchantId() + "'")).isEqualTo(1);
    }

    @Test
    void whenTheEncryptionKeyChanged_theSecretIsEncryptedAgain() {
        // a value left by a run with another key
        String oldKeyValue = new SecretCipher("an-older-encryption-key-123456")
                .encrypt(PLAIN_SECRET, merchantId().toString());
        jdbc.update("UPDATE merchants SET webhook_secret_encrypted = ? WHERE id = ?", oldKeyValue, merchantId());
        assertThatThrownBy(() -> secrets.webhookSecretOf(merchants.findById(merchantId()).orElseThrow()))
                .isInstanceOf(IllegalStateException.class);

        provisioner.ensureConfiguredMerchant();

        Merchant m = merchants.findById(merchantId()).orElseThrow();
        assertThat(secrets.webhookSecretOf(m)).isEqualTo(PLAIN_SECRET);
        assertThat(m.getWebhookSecretEncrypted()).isNotEqualTo(oldKeyValue);
    }

    @Test
    void aSecretCopiedFromAnotherMerchant_isNotTrusted_andIsReplaced() {
        String copied = new SecretCipher("test-encryption-key-0123456789")
                .encrypt(PLAIN_SECRET, UUID.randomUUID().toString()); // encrypted for somebody else
        jdbc.update("UPDATE merchants SET webhook_secret_encrypted = ? WHERE id = ?", copied, merchantId());

        provisioner.ensureConfiguredMerchant();

        assertThat(secrets.webhookSecretOf(merchants.findById(merchantId()).orElseThrow())).isEqualTo(PLAIN_SECRET);
        assertThat(column("webhook_secret_encrypted")).isNotEqualTo(copied);
    }

    @Test
    void theKeyOfAnotherMerchant_isNeverTakenOver() {
        // the configured merchant disappears and somebody else holds its key
        jdbc.execute("TRUNCATE merchants CASCADE");
        jdbc.update("INSERT INTO merchants (id, name, api_key_hash, webhook_url, webhook_secret_encrypted) "
                        + "VALUES (?, 'Intruder', ?, 'https://other.example.com/hook', 'enc')",
                UUID.randomUUID(), ApiKeyHasher.sha256Hex(MERCHANT_KEY));

        assertThatThrownBy(() -> provisioner.ensureConfiguredMerchant())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Another merchant");
    }
}