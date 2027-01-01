package com.wagba.simulator.webhook;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** ONE notification. Its id is the event id the merchant sees: it is the same on every try and every replay. */
@Entity
@Table(name = "webhook_events")
@Getter
@Setter
@NoArgsConstructor
public class WebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Convert(converter = WebhookEventTypeConverter.class)
    @Column(name = "event_type", nullable = false, length = 100)
    private WebhookEventType eventType;

    @Column(name = "payment_intent_id", nullable = false)
    private UUID paymentIntentId;

    /** Only for refund.* events. */
    @Column(name = "refund_id")
    private UUID refundId;

    /** The body that is signed and sent. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WebhookEventStatus status = WebhookEventStatus.Pending;

    /** 2 for the duplicate scenario, plus one for every replay. */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "deliveries_wanted", nullable = false)
    private int deliveriesWanted = 1;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "deliveries_succeeded", nullable = false)
    private int deliveriesSucceeded;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    /** When to try next. Always set while the event is Pending, always empty afterwards. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    /** A new notification, waiting to be sent at firstAttemptAt. */
    public static WebhookEvent pending(UUID merchantId, WebhookEventType type, UUID paymentIntentId, UUID refundId,
                                       Map<String, Object> payload, Instant firstAttemptAt) {
        WebhookEvent e = new WebhookEvent();
        e.setMerchantId(merchantId);
        e.setEventType(type);
        e.setPaymentIntentId(paymentIntentId);
        e.setRefundId(refundId);
        e.setPayload(payload);
        e.setNextAttemptAt(firstAttemptAt);
        return e;
    }
}