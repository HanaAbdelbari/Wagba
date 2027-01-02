package com.wagba.simulator.persistence;

import com.wagba.simulator.IntegrationTestBase;
import com.wagba.simulator.payment.IntentScenario;
import com.wagba.simulator.payment.IntentStatus;
import com.wagba.simulator.payment.PaymentIntent;
import com.wagba.simulator.payment.PaymentIntentRepository;
import com.wagba.simulator.refund.Refund;
import com.wagba.simulator.refund.RefundRepository;
import com.wagba.simulator.refund.RefundScenario;
import com.wagba.simulator.refund.RefundStatus;
import com.wagba.simulator.security.ApiKeyHasher;
import com.wagba.simulator.webhook.WebhookDeliveryAttempt;
import com.wagba.simulator.webhook.WebhookDeliveryAttemptRepository;
import com.wagba.simulator.webhook.WebhookEvent;
import com.wagba.simulator.webhook.WebhookEventRepository;
import com.wagba.simulator.webhook.WebhookEventStatus;
import com.wagba.simulator.webhook.WebhookEventType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PersistenceIntegrationTest extends IntegrationTestBase {

    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant PAST = NOW.minusSeconds(60);
    private static final Instant FUTURE = NOW.plusSeconds(60);

    @Autowired
    PaymentIntentRepository intents;
    @Autowired
    RefundRepository refunds;
    @Autowired
    WebhookEventRepository events;
    @Autowired
    WebhookDeliveryAttemptRepository attempts;

    // ------------------------------------------------------------------ helpers

    private PaymentIntent newIntent(UUID merchant, String key, IntentScenario scenario) {
        PaymentIntent p = new PaymentIntent();
        p.setMerchantId(merchant);
        p.setMerchantReference("attempt-" + key);
        p.setIdempotencyKey(key);
        p.setRequestHash("a".repeat(64));
        p.setAmountMinor(15000);
        p.setCurrency("EGP");
        p.setScenario(scenario);
        p.setMetadata(Map.of("orderId", "order-1", "channel", "web"));
        return p;
    }

    private PaymentIntent newIntent(String key) {
        return newIntent(merchantId(), key, IntentScenario.Success);
    }

    private PaymentIntent paidIntent(String key) {
        PaymentIntent p = newIntent(key);
        p.succeed(NOW);
        return intents.saveAndFlush(p);
    }

    private Refund newRefund(UUID merchant, UUID intentId, String key, long amount) {
        Refund r = new Refund();
        r.setMerchantId(merchant);
        r.setPaymentIntentId(intentId);
        r.setIdempotencyKey(key);
        r.setRequestHash("b".repeat(64));
        r.setAmountMinor(amount);
        r.setReason("Customer cancelled");
        r.setScenario(RefundScenario.Success);
        return r;
    }

    private UUID anotherMerchant() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO merchants (id, name, api_key_hash, webhook_url, webhook_secret_encrypted) "
                        + "VALUES (?, 'Other', ?, 'https://other.example.com/hook', 'enc')",
                id, ApiKeyHasher.sha256Hex("other-key-" + id));
        return id;
    }

    private WebhookDeliveryAttempt attempt(UUID eventId, int number, Integer status, String error, boolean succeeded) {
        WebhookDeliveryAttempt a = new WebhookDeliveryAttempt();
        a.setEventId(eventId);
        a.setAttemptNumber(number);
        a.setHttpStatus(status);
        a.setErrorMessage(error);
        a.setDurationMs(25);
        a.setSucceeded(succeeded);
        return a;
    }

    // ------------------------------------------------------------ payment intents

    @Test
    void anIntentIsStored_andReadBackExactly() {
        PaymentIntent saved = intents.saveAndFlush(newIntent("key-1"));

        PaymentIntent loaded = intents.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getMerchantId()).isEqualTo(merchantId());
        assertThat(loaded.getStatus()).isEqualTo(IntentStatus.RequiresProcessing);
        assertThat(loaded.getScenario()).isEqualTo(IntentScenario.Success);
        assertThat(loaded.getCurrency()).isEqualTo("EGP");
        assertThat(loaded.getAmountMinor()).isEqualTo(15000);
        assertThat(loaded.getRefundedMinor()).isZero();
        assertThat(loaded.getMetadata()).containsEntry("orderId", "order-1").containsEntry("channel", "web");
        assertThat(loaded.getResolveAt()).isNull();
        assertThat(loaded.getVersion()).isNotNull();
        assertThat(loaded.getCreatedAt()).isNotNull();
    }

    @Test
    void aRepeatedCreate_findsItsIntent_andAMerchantOnlySeesItsOwn() {
        PaymentIntent saved = intents.saveAndFlush(newIntent("same-key"));
        UUID other = anotherMerchant();

        assertThat(intents.findByMerchantIdAndIdempotencyKey(merchantId(), "same-key")).isPresent();
        assertThat(intents.findByMerchantIdAndIdempotencyKey(other, "same-key")).isEmpty();
        assertThat(intents.findByIdAndMerchantId(saved.getId(), merchantId())).isPresent();
        assertThat(intents.findByIdAndMerchantId(saved.getId(), other)).isEmpty();

        // the same merchant cannot create a second payment with the same key ...
        assertThatThrownBy(() -> intents.saveAndFlush(newIntent("same-key")))
                .isInstanceOf(DataIntegrityViolationException.class);
        // ... but another merchant can use that key
        intents.saveAndFlush(newIntent(other, "same-key", IntentScenario.Success));
    }

    @Test
    void theProcessingState_isStored_withItsTimeToFinish() {
        PaymentIntent p = newIntent(merchantId(), "key-delayed", IntentScenario.Delayed);
        p.startProcessing(FUTURE);
        PaymentIntent saved = intents.saveAndFlush(p);

        PaymentIntent loaded = intents.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(IntentStatus.Processing);
        assertThat(loaded.getResolveAt()).isEqualTo(FUTURE);
        assertThat(loaded.getResolvedAt()).isNull();

        loaded.fail("CARD_DECLINED", "Your card was declined", NOW);
        intents.saveAndFlush(loaded);
        PaymentIntent failed = intents.findById(saved.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(IntentStatus.Failed);
        assertThat(failed.getFailureCode()).isEqualTo("CARD_DECLINED");
        assertThat(failed.getResolvedAt()).isEqualTo(NOW);
        assertThat(failed.getVersion()).isGreaterThan(saved.getVersion());
    }

    @Test
    void theDueIntents_areOnlyThoseProcessingWithATimeThatCame_oldestFirst() {
        PaymentIntent due2 = newIntent(merchantId(), "due-2", IntentScenario.Delayed);
        due2.startProcessing(NOW.minusSeconds(10));
        PaymentIntent due1 = newIntent(merchantId(), "due-1", IntentScenario.Delayed);
        due1.startProcessing(NOW.minusSeconds(120));
        PaymentIntent later = newIntent(merchantId(), "later", IntentScenario.Delayed);
        later.startProcessing(FUTURE);
        PaymentIntent never = newIntent(merchantId(), "never", IntentScenario.NeverResolves);
        never.startProcessing(null);
        PaymentIntent done = newIntent(merchantId(), "done", IntentScenario.Delayed);
        done.startProcessing(PAST);
        done.succeed(NOW);
        PaymentIntent fresh = newIntent("fresh");
        intents.saveAllAndFlush(List.of(due2, due1, later, never, done, fresh));

        assertThat(intents.findDueIds(NOW, 10)).containsExactly(due1.getId(), due2.getId());
        assertThat(intents.findDueIds(NOW, 1)).containsExactly(due1.getId());
        assertThat(intents.findDueIds(NOW.minusSeconds(600), 10)).isEmpty();
    }

    @Test
    void theDatabase_refusesWhatTheEntityRefuses() {
        PaymentIntent p = intents.saveAndFlush(newIntent("key-rules"));

        // a final status without its finish time
        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET status = 'Succeeded' WHERE id = ?", p.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        // a refund on a payment that did not succeed
        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET refunded_minor = 1 WHERE id = ?", p.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        // a payment being processed with no time to finish (and not a NeverResolves one)
        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET status = 'Processing' WHERE id = ?", p.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------------------------------------------------------------------- refunds

    @Test
    void aRefund_isStored_withItsAmountSetAsideOnThePayment() {
        PaymentIntent paid = paidIntent("key-paid");
        paid.reserveRefund(5000);
        intents.saveAndFlush(paid);
        Refund saved = refunds.saveAndFlush(newRefund(merchantId(), paid.getId(), "refund-1", 5000));

        assertThat(intents.findById(paid.getId()).orElseThrow().getRefundedMinor()).isEqualTo(5000);
        Refund loaded = refunds.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo(RefundStatus.Pending);
        assertThat(loaded.getAmountMinor()).isEqualTo(5000);
        assertThat(loaded.getReason()).isEqualTo("Customer cancelled");
        assertThat(refunds.findByMerchantIdAndIdempotencyKey(merchantId(), "refund-1")).isPresent();
        assertThat(refunds.findByIdAndMerchantId(saved.getId(), anotherMerchant())).isEmpty();
        assertThatThrownBy(() -> refunds.saveAndFlush(newRefund(merchantId(), paid.getId(), "refund-1", 100)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aMerchant_cannotRefundThePaymentOfAnotherMerchant() {
        PaymentIntent paid = paidIntent("key-paid");
        UUID other = anotherMerchant();

        assertThatThrownBy(() -> refunds.saveAndFlush(newRefund(other, paid.getId(), "refund-x", 100)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theRefundedTotal_neverExceedsThePayment_evenBehindTheEntitysBack() {
        PaymentIntent paid = paidIntent("key-paid");
        paid.reserveRefund(15000);
        intents.saveAndFlush(paid);

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET refunded_minor = 15001 WHERE id = ?", paid.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(intents.findById(paid.getId()).orElseThrow().getRefundedMinor()).isEqualTo(15000);
    }

    @Test
    void theDueRefunds_areTheDelayedPendingOnesWhoseTimeCame() {
        PaymentIntent paid = paidIntent("key-paid");
        Refund due = newRefund(merchantId(), paid.getId(), "r-due", 100);
        due.setScenario(RefundScenario.Delayed);
        due.setResolveAt(PAST);
        Refund later = newRefund(merchantId(), paid.getId(), "r-later", 100);
        later.setScenario(RefundScenario.Delayed);
        later.setResolveAt(FUTURE);
        Refund immediate = newRefund(merchantId(), paid.getId(), "r-now", 100);
        Refund done = newRefund(merchantId(), paid.getId(), "r-done", 100);
        done.setScenario(RefundScenario.Delayed);
        done.setResolveAt(PAST);
        done.succeed(NOW);
        refunds.saveAllAndFlush(List.of(due, later, immediate, done));

        assertThat(refunds.findDueIds(NOW, 10)).containsExactly(due.getId());
        assertThat(refunds.findByPaymentIntentIdOrderByCreatedAtAsc(paid.getId()))
                .extracting(Refund::getIdempotencyKey)
                .containsExactlyInAnyOrder("r-due", "r-later", "r-now", "r-done");
    }

    // --------------------------------------------------------------------- webhooks

    @Test
    void aNotification_isStored_withItsTypeAsTheTextTheMerchantSees() {
        PaymentIntent paid = paidIntent("key-paid");
        Refund refund = refunds.saveAndFlush(newRefund(merchantId(), paid.getId(), "refund-1", 100));
        WebhookEvent saved = events.saveAndFlush(WebhookEvent.pending(merchantId(), WebhookEventType.REFUND_SUCCEEDED,
                paid.getId(), refund.getId(), Map.of("id", "evt-1", "amountMinor", 100), NOW));

        // in the table it is the text of the contract, not the name of the Java constant
        assertThat(jdbc.queryForObject("SELECT event_type FROM webhook_events WHERE id = ?", String.class, saved.getId()))
                .isEqualTo("refund.succeeded");

        WebhookEvent loaded = events.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getEventType()).isEqualTo(WebhookEventType.REFUND_SUCCEEDED);
        assertThat(loaded.getRefundId()).isEqualTo(refund.getId());
        assertThat(loaded.getPayload()).containsEntry("id", "evt-1");
        assertThat(loaded.getStatus()).isEqualTo(WebhookEventStatus.Pending);
        assertThat(loaded.getDeliveriesWanted()).isEqualTo(1);
        assertThat(loaded.getDeliveriesSucceeded()).isZero();
        assertThat(loaded.getAttemptCount()).isZero();
        assertThat(loaded.getNextAttemptAt()).isEqualTo(NOW);
        assertThat(loaded.getCreatedAt()).isNotNull();
    }

    @Test
    void aPaymentGetsOneNotificationOfEachType_andTheDueOnesAreFoundByTime() {
        PaymentIntent paid = paidIntent("key-paid");
        WebhookEvent first = events.saveAndFlush(WebhookEvent.pending(merchantId(), WebhookEventType.PAYMENT_SUCCEEDED,
                paid.getId(), null, Map.of("id", "evt-1"), NOW));

        // the job running twice must not announce the same result twice
        assertThatThrownBy(() -> events.saveAndFlush(WebhookEvent.pending(merchantId(),
                WebhookEventType.PAYMENT_SUCCEEDED, paid.getId(), null, Map.of("id", "evt-2"), NOW)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(events.findDueIds(NOW.minusSeconds(1), 10)).isEmpty();
        assertThat(events.findDueIds(NOW, 10)).containsExactly(first.getId());
        assertThat(events.findByPaymentIntentIdOrderByCreatedAtAsc(paid.getId())).hasSize(1);
    }

    @Test
    void everyTryIsRecorded_inOrder_andOnlyA2xxAnswerIsASuccess() {
        PaymentIntent paid = paidIntent("key-paid");
        WebhookEvent event = events.saveAndFlush(WebhookEvent.pending(merchantId(), WebhookEventType.PAYMENT_SUCCEEDED,
                paid.getId(), null, Map.of("id", "evt-1"), NOW));

        attempts.saveAllAndFlush(List.of(
                attempt(event.getId(), 3, 200, null, true),
                attempt(event.getId(), 1, null, "Connection refused", false),
                attempt(event.getId(), 2, 500, null, false)));

        assertThat(attempts.findByEventIdOrderByAttemptNumberAsc(event.getId()))
                .extracting(WebhookDeliveryAttempt::getAttemptNumber).containsExactly(1, 2, 3);
        assertThat(attempts.findByEventIdOrderByAttemptNumberAsc(event.getId()).get(0).getHttpStatus()).isNull();
        assertThat(attempts.findByEventIdOrderByAttemptNumberAsc(event.getId()).get(0).getAttemptedAt()).isNotNull();

        assertThatThrownBy(() -> attempts.saveAndFlush(attempt(event.getId(), 4, 500, null, true)))
                .isInstanceOf(DataIntegrityViolationException.class);   // a 500 is not a success
        assertThatThrownBy(() -> attempts.saveAndFlush(attempt(event.getId(), 5, null, null, false)))
                .isInstanceOf(DataIntegrityViolationException.class);   // neither an answer nor an error
        assertThatThrownBy(() -> attempts.saveAndFlush(attempt(event.getId(), 1, 200, null, true)))
                .isInstanceOf(DataIntegrityViolationException.class);   // the same number twice
    }
}