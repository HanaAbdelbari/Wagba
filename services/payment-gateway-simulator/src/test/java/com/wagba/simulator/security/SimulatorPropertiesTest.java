package com.wagba.simulator.security;

import com.wagba.simulator.security.SimulatorProperties.Merchant;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatorPropertiesTest {

    private static final UUID ID = UUID.randomUUID();
    private static final String API_KEY = "merchant-key-0123456789";
    private static final String DEVELOPER_KEY = "developer-key-0123456789";
    private static final String SECRET = "webhook-secret-0123456789";
    private static final String URL = "http://localhost:5005/webhooks/payment-gateway";

    private static SimulatorProperties props(UUID id, String name, String apiKey, String url, String secret,
                                             String developerKey) {
        return new SimulatorProperties(new Merchant(id, name, apiKey, url, secret), developerKey);
    }

    @Test
    void aCompleteConfiguration_isAccepted() {
        SimulatorProperties p = props(ID, "Wagba Payments", API_KEY, URL, SECRET, DEVELOPER_KEY);

        assertThat(p.merchant().id()).isEqualTo(ID);
        assertThat(p.developerKey()).isEqualTo(DEVELOPER_KEY);
        assertThatCode(() -> props(ID, "Wagba", API_KEY, "https://payments.example.com/hook", SECRET, DEVELOPER_KEY))
                .doesNotThrowAnyException();
    }

    @Test
    void aMissingMerchantOrAMissingIdOrName_isRefused() {
        assertThatThrownBy(() -> new SimulatorProperties(null, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant");
        assertThatThrownBy(() -> props(null, "Wagba", API_KEY, URL, SECRET, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant.id");
        assertThatThrownBy(() -> props(ID, " ", API_KEY, URL, SECRET, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant.name");
        assertThatThrownBy(() -> props(ID, null, API_KEY, URL, SECRET, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("merchant.name");
    }

    @Test
    void shortOrMissingSecrets_areRefused() {
        assertThatThrownBy(() -> props(ID, "Wagba", "short", URL, SECRET, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("api-key");
        assertThatThrownBy(() -> props(ID, "Wagba", null, URL, SECRET, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("api-key");
        assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, URL, "short", DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("webhook-secret");
        assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, URL, SECRET, "short"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("developer-key");
        assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, URL, SECRET, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("developer-key");
    }

    @Test
    void oneSecretUsedForTwoPurposes_isRefused() {
        // otherwise the merchant could use the test controls, or a leaked webhook secret could place payments
        assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, URL, SECRET, API_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("different");
        assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, URL, API_KEY, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("webhook secret");
        assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, URL, DEVELOPER_KEY, DEVELOPER_KEY))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aWebhookAddressThatIsNotAWebAddress_isRefused() {
        for (String bad : new String[]{null, "", "   ", "not a url", "ftp://payments.example.com/hook",
                "http://", "localhost:5005/webhooks", "/webhooks/payment-gateway"}) {
            assertThatThrownBy(() -> props(ID, "Wagba", API_KEY, bad, SECRET, DEVELOPER_KEY))
                    .as("url '%s'", bad)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("webhook-url");
        }
    }
}