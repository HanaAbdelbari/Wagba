package com.wagba.orders.order;

import com.wagba.orders.common.Timestamped;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "orders")
@Getter
@Setter
@NoArgsConstructor
public class Order extends Timestamped {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Readable number from order_number_seq. The database assigns it on insert and Hibernate reads it back. */
    @Generated
    @Column(name = "order_number", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long orderNumber;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "restaurant_id", nullable = false)
    private UUID restaurantId;

    @Column(name = "restaurant_name", nullable = false, length = 150)
    private String restaurantName;

    /** Changed only through moveTo(), so the state machine and the paid_at rules cannot be skipped. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    @Setter(AccessLevel.NONE)
    private OrderStatus status = OrderStatus.PendingPayment;

    // the column is CHAR(3), so Hibernate must be told it is not a VARCHAR
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "subtotal_minor", nullable = false)
    private long subtotalMinor;

    @Column(name = "delivery_fee_minor", nullable = false)
    private long deliveryFeeMinor;

    @Column(name = "total_minor", nullable = false)
    private long totalMinor;

    /** Snapshot: recipient, phone, address text, optional coordinates. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "delivery_address", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> deliveryAddress;

    @Column(name = "customer_note")
    private String customerNote;

    /** Also holds the restaurant's reason when it rejects the order. */
    @Column(name = "cancellation_reason")
    private String cancellationReason;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "quoted_at", nullable = false)
    private Instant quotedAt;

    @Column(name = "payment_expires_at", nullable = false)
    private Instant paymentExpiresAt;

    @Column(name = "paid_at")
    @Setter(AccessLevel.NONE)
    private Instant paidAt;

    @Version
    private Integer version;

    /**
     * The only way to change the status. It asks the state machine first, and it sets paid_at
     * when the order becomes paid, so the row always satisfies the database checks.
     */
    public void moveTo(OrderStatus target, OrderSource source, Instant now) {
        OrderStateMachine.requireMove(status, target, source);
        if (target.requiresPayment() && paidAt == null) {
            paidAt = now;
        }
        status = target;
    }

    /** Money was collected: a cancellation or rejection must be followed by a refund. */
    public boolean isPaid() {
        return paidAt != null;
    }
}