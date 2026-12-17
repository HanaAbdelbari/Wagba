package com.wagba.orders.order;

import com.wagba.orders.common.Correlation;
import com.wagba.orders.common.IllegalOrderTransitionException;
import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderCancellationService {

    private final OrderRepository orders;
    private final OrderStatusHistoryRepository history;
    private final OutboxService outbox;
    private final OrderDetailsLoader loader;
    private final Clock clock;

    /**
     * One transaction: the status, the timeline row and the event are saved together or not at all.
     * Cancelling an order that is already cancelled changes nothing and publishes nothing.
     */
    @Transactional
    public OrderDetails cancel(UUID customerId, UUID orderId, String rawReason) {
        // 1. Is it the customer's order? Asked WITHOUT a lock, so a stranger cannot hold a lock on it.
        orders.findByIdAndCustomerId(orderId, customerId).orElseThrow(OrderNotFoundException::new);

        // 2. Lock the row and read it again: whatever happens next sees the newest status.
        //Pessimistic Write Lock is in repository
        Order order = orders.findByIdForUpdate(orderId).orElseThrow(OrderNotFoundException::new);

        OrderStatus before = order.getStatus();
        if (before == OrderStatus.Cancelled) {
            return loader.load(order);
        }
        if (!OrderStateMachine.canMove(before, OrderStatus.Cancelled, OrderSource.Customer)) {
            throw new IllegalOrderTransitionException(whyItCannotBeCancelled(before));
        }

        String reason = cleanReason(rawReason);
        order.moveTo(OrderStatus.Cancelled, OrderSource.Customer, clock.instant());
        order.setCancellationReason(reason);
        orders.saveAndFlush(order); // flush first so the event carries the new version

        history.save(OrderStatusHistory.of(order.getId(), before, OrderStatus.Cancelled, OrderSource.Customer,
                customerId, reason, Correlation.currentId()));
        outbox.publish("Order", order.getId(), OrderEventPayloads.version(order), "OrderCancelled",
                OrderEventPayloads.cancelled(order, before, OrderSource.Customer, reason));

        return loader.load(order);
    }

    private static String whyItCannotBeCancelled(OrderStatus status) {
        return switch (status) {
            case Completed -> "This order is already completed, so it cannot be cancelled";
            case Rejected -> "This order was rejected by the restaurant, so there is nothing to cancel";
            default -> "The restaurant has already accepted this order, so it can no longer be cancelled";
        };
    }

    private static String cleanReason(String reason) {
        return reason == null || reason.isBlank() ? null : reason.trim();
    }
}