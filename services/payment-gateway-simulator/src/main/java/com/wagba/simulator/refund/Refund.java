package com.wagba.simulator.refund;

import com.wagba.simulator.common.Timestamped;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refunds")
@Getter
@Setter
@NoArgsConstructor
public class Refund extends Timestamped {

    private static final int MAX_CODE = 100;
    private static final int MAX_MESSAGE = 300;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(name = "payment_intent_id", nullable = false)
    private UUID paymentIntentId;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(length = 300)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Setter(AccessLevel.NONE)
    private RefundStatus status = RefundStatus.Pending;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private RefundScenario scenario;

    /** When the job finishes a Delayed refund. */
    @Column(name = "resolve_at")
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

    @Version
    private Integer version;

    public void succeed(Instant now) {
        RefundStateMachine.requireMove(status, RefundStatus.Succeeded);
        this.status = RefundStatus.Succeeded;
        this.resolvedAt = now;
    }

    public void fail(String code, String message, Instant now) {
        RefundStateMachine.requireMove(status, RefundStatus.Failed);
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("A failure needs a code");
        }
        this.status = RefundStatus.Failed;
        this.resolvedAt = now;
        this.failureCode = cut(code, MAX_CODE);
        this.failureMessage = cut(message, MAX_MESSAGE);
    }

    private static String cut(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}