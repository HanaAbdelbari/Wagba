package com.wagba.simulator.webhook;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookEventTypeTest {

    @Test
    void theTexts_areExactlyTheOnesTheDatabaseAllows() {
        // the list of ck_events_type in V1__init_simulator_schema.sql
        assertThat(Arrays.stream(WebhookEventType.values()).map(WebhookEventType::value))
                .containsExactlyInAnyOrder("payment_intent.succeeded", "payment_intent.failed",
                        "payment_intent.timed_out", "refund.succeeded", "refund.failed");
    }

    @Test
    void everyType_survivesAnotherRoundThroughItsText() {
        for (WebhookEventType type : WebhookEventType.values()) {
            assertThat(WebhookEventType.fromValue(type.value())).isEqualTo(type);
        }
    }

    @Test
    void onlyRefundTypes_areRefundEvents() {
        assertThat(WebhookEventType.REFUND_SUCCEEDED.isRefund()).isTrue();
        assertThat(WebhookEventType.REFUND_FAILED.isRefund()).isTrue();
        assertThat(WebhookEventType.PAYMENT_SUCCEEDED.isRefund()).isFalse();
        assertThat(WebhookEventType.PAYMENT_FAILED.isRefund()).isFalse();
        assertThat(WebhookEventType.PAYMENT_TIMED_OUT.isRefund()).isFalse();
    }

    @Test
    void anUnknownText_isRefused_andTheConverterKeepsNullAsNull() {
        assertThatThrownBy(() -> WebhookEventType.fromValue("payment_intent.exploded"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> WebhookEventType.fromValue("PAYMENT_SUCCEEDED"))
                .isInstanceOf(IllegalArgumentException.class);

        WebhookEventTypeConverter converter = new WebhookEventTypeConverter();
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isNull();
        assertThat(converter.convertToDatabaseColumn(WebhookEventType.REFUND_FAILED)).isEqualTo("refund.failed");
        assertThat(converter.convertToEntityAttribute("refund.failed")).isEqualTo(WebhookEventType.REFUND_FAILED);
    }
}