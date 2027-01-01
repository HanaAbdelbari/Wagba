package com.wagba.simulator.payment;

import com.wagba.simulator.common.RefundNotAllowedException;
import com.wagba.simulator.common.Timestamped;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "payment_intents")
@Getter
@Setter
@NoArgsConstructor
public class PaymentIntent extends Timestamped {

    private static final int MAX_CODE = 100;
    private static final int MAX_MESSAGE = 300;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    /** What the merchant calls this payment (Payments sends its attempt id). */
    @Column(name = "merchant_reference", nullable = false, length = 150)
    private String merchantReference;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    /** Changed only by the methods below, so the rules and the database checks cannot be skipped. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Setter(AccessLevel.NONE)
    private IntentStatus status = IntentStatus.RequiresProcessing;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private IntentScenario scenario;

    /** When the job finishes this payment. Null for NeverResolves: a developer finishes that one by hand. */
    @Column(name = "resolve_at")
    @Setter(AccessLevel.NONE)
    private Instant resolveAt;

    @Column(name = "resolved_at")
    @Setter(AccessLevel.NONE)
    private Instant resolvedAt;

    @Column(name = "failure_code", length = MAX_CODE)
    @Setter(AccessLevel.NONE)
    private String failureCode;

    @Column(name = "failure_message", length = MAX_MESSAGE)
    @Setter(AccessLevel.NONE)
    private String failureMessage;

    /** Sum of the refunds that are Pending or Succeeded. */
    @Column(name = "refunded_minor", nullable = false)
    @Setter(AccessLevel.NONE)
    private long refundedMinor;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> metadata;

    @Version
    private Integer version;

    // ------------------------------------------------------------------ processing

    /** The scenario needs time: the job will finish the payment at resolveAt (null only for NeverResolves). */
    public void startProcessing(Instant resolveAt) {
        IntentStateMachine.requireMove(status, IntentStatus.Processing);
        if (scenario == IntentScenario.NeverResolves) {
            if (resolveAt != null) {
                throw new IllegalArgumentException("A payment that never resolves has no resolve time");
            }
        } else if (resolveAt == null) {
            throw new IllegalArgumentException("A payment that is processing needs a time to be finished");
        }
        this.resolveAt = resolveAt;
        this.status = IntentStatus.Processing;
    }

    public void succeed(Instant now) {
        finish(IntentStatus.Succeeded, now, null, null);
    }

    public void fail(String code, String message, Instant now) {
        finish(IntentStatus.Failed, now, requireCode(code), message);
    }

    public void timeOut(String code, String message, Instant now) {
        finish(IntentStatus.TimedOut, now, requireCode(code), message);
    }

    private void finish(IntentStatus target, Instant now, String code, String message) {
        IntentStateMachine.requireMove(status, target);
        this.status = target;
        this.resolvedAt = now;
        this.failureCode = cut(code, MAX_CODE);
        this.failureMessage = cut(message, MAX_MESSAGE);
    }

    // --------------------------------------------------------------------- refunds

    public long refundableMinor() {
        return amountMinor - refundedMinor;
    }

    /** Sets aside part of the payment for a refund. The database refuses the same mistakes (ck_intents_refunded). */
    public void reserveRefund(long amount) {
        if (status != IntentStatus.Succeeded) {
            throw new RefundNotAllowedException("Only a payment that succeeded can be refunded");
        }
        if (amount < 1) {
            throw new IllegalArgumentException("A refund must be at least 1");
        }
        if (amount > refundableMinor()) {
            throw new RefundNotAllowedException("The refund is " + amount + " but only " + refundableMinor()
                    + " of this payment is left to refund");
        }
        refundedMinor += amount;
    }

    /** A refund that failed gives its amount back, so it can be asked again. */
    public void releaseRefund(long amount) {
        if (amount < 1 || amount > refundedMinor) {
            throw new IllegalStateException("Cannot release " + amount + ": only " + refundedMinor + " is set aside");
        }
        refundedMinor -= amount;
    }

    // --------------------------------------------------------------------- helpers

    private static String requireCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("A failure needs a code");
        }
        return code.trim();
    }

    private static String cut(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}