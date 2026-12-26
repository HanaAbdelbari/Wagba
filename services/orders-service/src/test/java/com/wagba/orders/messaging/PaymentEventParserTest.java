package com.wagba.orders.messaging;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentEventParserTest {

    private final PaymentEventParser parser = new PaymentEventParser(JsonMapper.builder().build());

    private final UUID eventId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();
    private final UUID correlationId = UUID.randomUUID();

    private byte[] event(String eventType, String eventIdValue, String payload, String aggregateId, String correlation) {
        return """
                { "eventId": %s, "eventType": %s, "version": 1, "occurredAt": "2026-12-24T10:00:00Z",
                  "correlationId": %s, "aggregateType": "Payment", "aggregateId": %s,
                  "aggregateVersion": 1, "payload": %s }
                """.formatted(eventIdValue, eventType, correlation, aggregateId, payload)
                .getBytes(StandardCharsets.UTF_8);
    }

    private String successPayload(String amount, String currency) {
        return "{ \"orderId\": \"%s\", \"paymentId\": \"%s\", \"amountMinor\": %s, \"currency\": %s }"
                .formatted(orderId, paymentId, amount, currency);
    }

    private byte[] success(String payload) {
        return event("\"PaymentSucceeded\"", "\"" + eventId + "\"", payload, "\"" + paymentId + "\"",
                "\"" + correlationId + "\"");
    }

    @Test
    void aSuccess_isParsed() {
        PaymentResult r = parser.parse(success(successPayload("16500", "\"EGP\""))).orElseThrow();

        assertThat(r.succeeded()).isTrue();
        assertThat(r.eventId()).isEqualTo(eventId);
        assertThat(r.orderId()).isEqualTo(orderId);
        assertThat(r.paymentId()).isEqualTo(paymentId);
        assertThat(r.amountMinor()).isEqualTo(16500L);
        assertThat(r.currency()).isEqualTo("EGP");
        assertThat(r.correlationId()).isEqualTo(correlationId);
    }

    @Test
    void aFailure_isParsed_withoutAnAmount() {
        byte[] body = event("\"PaymentFailed\"", "\"" + eventId + "\"",
                "{ \"orderId\": \"%s\", \"paymentId\": \"%s\", \"failureCode\": \"CARD_DECLINED\", "
                        .formatted(orderId, paymentId) + "\"failureMessage\": \"Your card was declined\" }",
                "\"" + paymentId + "\"", "null");

        PaymentResult r = parser.parse(body).orElseThrow();

        assertThat(r.succeeded()).isFalse();
        assertThat(r.type()).isEqualTo(PaymentResult.Type.FAILED);
        assertThat(r.amountMinor()).isNull();
        assertThat(r.failureCode()).isEqualTo("CARD_DECLINED");
        assertThat(r.failureMessage()).isEqualTo("Your card was declined");
        assertThat(r.correlationId()).isNull();
    }

    @Test
    void aFailure_withNoReasonAtAll_isStillValid_andLongTextIsCut() {
        PaymentResult bare = parser.parse(event("\"PaymentFailed\"", "\"" + eventId + "\"",
                "{ \"orderId\": \"%s\", \"paymentId\": \"%s\" }".formatted(orderId, paymentId), "null", "null")).orElseThrow();
        assertThat(bare.failureCode()).isNull();
        assertThat(bare.failureMessage()).isNull();

        PaymentResult longText = parser.parse(event("\"PaymentFailed\"", "\"" + eventId + "\"",
                "{ \"orderId\": \"%s\", \"paymentId\": \"%s\", \"failureCode\": \"%s\", \"failureMessage\": \"%s\" }"
                        .formatted(orderId, paymentId, "c".repeat(200), "m".repeat(500)), "null", "null")).orElseThrow();
        assertThat(longText.failureCode()).hasSize(100);
        assertThat(longText.failureMessage()).hasSize(300);
    }

    @Test
    void aNewKindOfPaymentEvent_isIgnored_notRejected() {
        byte[] body = event("\"PaymentPending\"", "\"abc\"", "{ \"whatever\": 1 }", "null", "null");

        assertThat(parser.parse(body)).isEmpty();
    }

    @Test
    void bodiesThatAreNotJsonObjects_areInvalid() {
        assertThatThrownBy(() -> parser.parse("not json".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> parser.parse(new byte[0])).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> parser.parse("[1, 2]".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> parser.parse("{ \"hello\": 1 }".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidEventException.class).hasMessageContaining("eventType");
    }

    @Test
    void aMissingOrBrokenEventId_isInvalid() {
        assertThatThrownBy(() -> parser.parse(event("\"PaymentSucceeded\"", "null",
                successPayload("100", "\"EGP\""), "null", "null")))
                .isInstanceOf(InvalidEventException.class).hasMessageContaining("eventId");
        assertThatThrownBy(() -> parser.parse(event("\"PaymentSucceeded\"", "\"abc\"",
                successPayload("100", "\"EGP\""), "null", "null")))
                .isInstanceOf(InvalidEventException.class).hasMessageContaining("eventId");
    }

    @Test
    void aMissingPayloadOrIds_areInvalid() {
        assertThatThrownBy(() -> parser.parse(success("null")))
                .isInstanceOf(InvalidEventException.class).hasMessageContaining("payload");
        assertThatThrownBy(() -> parser.parse(success("{ \"paymentId\": \"%s\", \"amountMinor\": 1, \"currency\": \"EGP\" }"
                .formatted(paymentId)))).isInstanceOf(InvalidEventException.class).hasMessageContaining("orderId");
        assertThatThrownBy(() -> parser.parse(success("{ \"orderId\": \"%s\", \"amountMinor\": 1, \"currency\": \"EGP\" }"
                .formatted(orderId)))).isInstanceOf(InvalidEventException.class).hasMessageContaining("paymentId");
        assertThatThrownBy(() -> parser.parse(success("{ \"orderId\": \"abc\", \"paymentId\": \"%s\" }".formatted(paymentId))))
                .isInstanceOf(InvalidEventException.class).hasMessageContaining("orderId");
    }

    @Test
    void anAggregateThatIsNotThePaymentInThePayload_isInvalid() {
        byte[] body = event("\"PaymentSucceeded\"", "\"" + eventId + "\"", successPayload("100", "\"EGP\""),
                "\"" + UUID.randomUUID() + "\"", "null");

        assertThatThrownBy(() -> parser.parse(body)).isInstanceOf(InvalidEventException.class)
                .hasMessageContaining("differ");
    }

    @Test
    void aSuccessNeedsAPositiveWholeAmount() {
        for (String bad : new String[]{"null", "0", "-5", "10.5", "\"100\""}) {
            assertThatThrownBy(() -> parser.parse(success(successPayload(bad, "\"EGP\""))))
                    .as("amount %s", bad)
                    .isInstanceOf(InvalidEventException.class).hasMessageContaining("amountMinor");
        }
    }

    @Test
    void aSuccessNeedsACurrency() {
        for (String bad : new String[]{"null", "\"egp\"", "\"EG\"", "\"EGPP\"", "5"}) {
            assertThatThrownBy(() -> parser.parse(success(successPayload("100", bad))))
                    .as("currency %s", bad)
                    .isInstanceOf(InvalidEventException.class).hasMessageContaining("currency");
        }
    }

    @Test
    void aBrokenCorrelationId_doesNotLoseTheEvent() {
        byte[] body = event("\"PaymentSucceeded\"", "\"" + eventId + "\"", successPayload("100", "\"EGP\""),
                "null", "\"not-a-uuid\"");

        assertThat(parser.parse(body).orElseThrow().correlationId()).isNull();
    }
}