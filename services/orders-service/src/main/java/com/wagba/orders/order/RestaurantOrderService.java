package com.wagba.orders.order;

import com.wagba.orders.common.Correlation;
import com.wagba.orders.common.IllegalOrderTransitionException;
import com.wagba.orders.common.InvalidRequestException;
import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.common.RestaurantNotActiveException;
import com.wagba.orders.directory.RestaurantAccess;
import com.wagba.orders.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/** The restaurant's side of an order. Every method is one transaction: status, timeline row and event together. */
@Service
@Transactional
@RequiredArgsConstructor
public class RestaurantOrderService {

    private final OrderRepository orders;
    private final RestaurantAccess access;
    private final OrderStatusHistoryRepository history;
    private final OutboxService outbox;
    private final OrderDetailsLoader loader;
    private final Clock clock;

    public OrderDetails accept(UUID ownerId, UUID orderId) {
        return move(ownerId, orderId, OrderStatus.Accepted, "OrderAccepted", null);
    }

    public OrderDetails reject(UUID ownerId, UUID orderId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new InvalidRequestException("A reason is required to reject an order");
        }
        return move(ownerId, orderId, OrderStatus.Rejected, "OrderRejected", reason.trim());
    }

    public OrderDetails startPreparation(UUID ownerId, UUID orderId) {
        return move(ownerId, orderId, OrderStatus.Preparing, "OrderPreparing", null);
    }

    public OrderDetails markReady(UUID ownerId, UUID orderId) {
        return move(ownerId, orderId, OrderStatus.Ready, "OrderReady", null);
    }

    public OrderDetails complete(UUID ownerId, UUID orderId) {
        return move(ownerId, orderId, OrderStatus.Completed, "OrderCompleted", null);
    }

    private OrderDetails move(UUID ownerId, UUID orderId, OrderStatus target, String eventType, String reason) {
        // 1. Is it a paid order of a restaurant of this owner? Asked WITHOUT a lock,
        //    so a stranger cannot hold a lock on somebody else's order.
        Order seen = orders.findById(orderId).filter(o -> o.getPaidAt() != null)
                .orElseThrow(OrderNotFoundException::new);
        if (!access.owns(ownerId, seen.getRestaurantId())) {
            throw new OrderNotFoundException();
        }

        // 2. Lock the row and read it again: a customer's cancel or a payment result arriving
        //    at the same moment waits here, and this code then sees the newest status.
        Order order = orders.findByIdForUpdate(orderId).orElseThrow(OrderNotFoundException::new);
        OrderStatus before = order.getStatus();

        if (before == target) {
            return loader.load(order); // the same action again: nothing to do, nothing to publish
        }
        if (!OrderStateMachine.canMove(before, target, OrderSource.Restaurant)) {
            throw new IllegalOrderTransitionException(refusal(target, before));
        }
        if (target == OrderStatus.Accepted && !access.isActive(order.getRestaurantId())) {
            throw new RestaurantNotActiveException();
        }

        order.moveTo(target, OrderSource.Restaurant, clock.instant());
        if (target == OrderStatus.Rejected) {
            order.setCancellationReason(reason); // the customer reads it in their order
        }
        orders.saveAndFlush(order); // flush first so the event carries the new version

        history.save(OrderStatusHistory.of(order.getId(), before, target, OrderSource.Restaurant,
                ownerId, reason, Correlation.currentId()));
        outbox.publish("Order", order.getId(), OrderEventPayloads.version(order), eventType,
                OrderEventPayloads.statusChanged(order, before, OrderSource.Restaurant, reason));

        return loader.load(order);
    }

    private static String refusal(OrderStatus target, OrderStatus before) {
        if (before == OrderStatus.Cancelled) {
            return "The customer cancelled this order, so there is nothing to do";
        }
        return switch (target) {
            case Accepted -> "Only an order waiting for the restaurant can be accepted. This order is " + before;
            case Rejected -> "Only an order waiting for the restaurant can be rejected. This order is " + before;
            case Preparing -> "Only an accepted order can start preparation. This order is " + before;
            case Ready -> "Only an order being prepared can be marked ready. This order is " + before;
            case Completed -> "Only a ready order can be completed. This order is " + before;
            default -> "This order cannot be moved to " + target + " from " + before;
        };
    }
}