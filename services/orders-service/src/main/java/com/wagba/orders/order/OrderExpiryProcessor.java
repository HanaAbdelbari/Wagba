package com.wagba.orders.order;

import com.wagba.orders.common.Correlation;
import com.wagba.orders.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Cancels ONE order whose payment window is over. Each call is its own transaction. */
@Service
@RequiredArgsConstructor
public class OrderExpiryProcessor {

    static final String REASON = "Payment window expired";

    private final OrderRepository orders;
    private final OrderStatusHistoryRepository history;
    private final OutboxService outbox;
    private final Clock clock;

    /**
     * Returns true when the order was cancelled, false when there was nothing to do.
     * The row is locked first and everything is checked AGAIN after the lock: a payment result
     * or a cancel by the customer may have got there first, and then this order is left alone.
     */
    @Transactional
    public boolean expire(UUID orderId) {
        Instant now = clock.instant();
        Order order = orders.findByIdForUpdate(orderId).orElse(null);
        if (order == null) {
            return false;
        }
        if (order.getStatus() != OrderStatus.PendingPayment || order.getPaymentExpiresAt().isAfter(now)) {
            return false;
        }

        order.moveTo(OrderStatus.Cancelled, OrderSource.System, now);
        order.setCancellationReason(REASON);
        orders.saveAndFlush(order); // flush first so the event carries the new version

        history.save(OrderStatusHistory.of(order.getId(), OrderStatus.PendingPayment, OrderStatus.Cancelled,
                OrderSource.System, null, REASON, Correlation.currentId()));
        outbox.publish("Order", order.getId(), OrderEventPayloads.version(order), "OrderCancelled",
                OrderEventPayloads.cancelled(order, OrderStatus.PendingPayment, OrderSource.System, REASON));
        return true;
    }
}