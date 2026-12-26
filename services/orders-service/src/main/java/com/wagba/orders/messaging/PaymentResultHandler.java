package com.wagba.orders.messaging;

import com.wagba.orders.common.Correlation;
import com.wagba.orders.order.Order;
import com.wagba.orders.order.OrderEventPayloads;
import com.wagba.orders.order.OrderRepository;
import com.wagba.orders.order.OrderSource;
import com.wagba.orders.order.OrderStatus;
import com.wagba.orders.order.OrderStatusHistory;
import com.wagba.orders.order.OrderStatusHistoryRepository;
import com.wagba.orders.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentResultHandler {

    public static final String CONSUMER_NAME = "orders-service.payment-events";

    public enum Outcome {CONFIRMED, PAYMENT_FAILED_RECORDED, REFUND_REQUESTED, IGNORED, DUPLICATE}

    private static final int MAX_REASON = 300;

    private final ProcessedMessageRepository processedMessages;
    private final OrderRepository orders;
    private final OrderStatusHistoryRepository history;
    private final OutboxService outbox;
    private final Clock clock;

    /**
     * ONE transaction: the "already processed" mark, the order, its timeline and the event commit together
     * or not at all. The order row is locked first, so a customer's cancel arriving at the same moment waits
     * and then sees the newest status.
     */
    @Transactional
    public Outcome handle(PaymentResult r) {
        // the same event delivered twice does nothing the second time
        if (processedMessages.insertIfAbsent(CONSUMER_NAME, r.eventId()) == 0) {
            return Outcome.DUPLICATE;
        }
        Order order = orders.findByIdForUpdate(r.orderId()).orElse(null);
        return r.succeeded() ? onSuccess(order, r) : onFailure(order, r);
    }

    // ------------------------------------------------------------------ success

    private Outcome onSuccess(Order order, PaymentResult r) {
        if (order == null) {
            log.warn("Payment {} succeeded for an order this service does not know ({}): asking for a refund",
                    r.paymentId(), r.orderId());
            return requestRefund(null, r, "The order is unknown to the orders service");
        }

        OrderStatus status = order.getStatus();
        if (status == OrderStatus.PendingPayment || status == OrderStatus.PaymentFailed) {
            if (!matches(order, r)) {
                log.error("Payment {} does not match order {} ({} {} paid, {} {} expected): asking for a refund",
                        r.paymentId(), order.getId(), r.amountMinor(), r.currency(),
                        order.getTotalMinor(), order.getCurrency());
                return requestRefund(order, r, "The payment amount does not match the order");
            }
            confirm(order, r);
            return Outcome.CONFIRMED;
        }
        if (status == OrderStatus.Cancelled) {
            // the order is not reopened: the customer gave it up before the money arrived
            return requestRefund(order, r, "The payment arrived after the order was cancelled");
        }
        log.warn("Payment {} succeeded for order {} that is already paid ({}): ignored",
                r.paymentId(), order.getId(), status);
        return Outcome.IGNORED;
    }

    private void confirm(Order order, PaymentResult r) {
        Instant now = clock.instant();
        OrderStatus before = order.getStatus();

        if (before == OrderStatus.PaymentFailed) {
            // an earlier attempt failed and a new one succeeded: the timeline shows both steps
            order.moveTo(OrderStatus.PendingPayment, OrderSource.Payment, now);
            history.save(OrderStatusHistory.of(order.getId(), OrderStatus.PaymentFailed, OrderStatus.PendingPayment,
                    OrderSource.Payment, null, "A new payment attempt was made", Correlation.currentId()));
        }
        order.moveTo(OrderStatus.AwaitingRestaurantAcceptance, OrderSource.Payment, now);
        orders.saveAndFlush(order); // flush first so the event carries the new version

        history.save(OrderStatusHistory.of(order.getId(), OrderStatus.PendingPayment,
                OrderStatus.AwaitingRestaurantAcceptance, OrderSource.Payment, null, null, Correlation.currentId()));
        outbox.publish("Order", order.getId(), OrderEventPayloads.version(order), "OrderConfirmed",
                OrderEventPayloads.confirmed(order, before, r.paymentId()));
    }

    private static boolean matches(Order order, PaymentResult r) {
        return r.amountMinor() != null && r.amountMinor() == order.getTotalMinor()
                && order.getCurrency().equals(r.currency());
    }

    /** The order is NOT changed: the money is Payments' business, the event tells it what to pay back. */
    private Outcome requestRefund(Order orderOrNull, PaymentResult r, String reason) {
        UUID orderId = r.orderId();
        int version = orderOrNull == null ? 0 : OrderEventPayloads.version(orderOrNull);
        outbox.publish("Order", orderId, version, "OrderRefundRequested",
                OrderEventPayloads.refundRequested(orderId, r.paymentId(), r.amountMinor(), r.currency(),
                        reason, orderOrNull));
        return Outcome.REFUND_REQUESTED;
    }

    // ------------------------------------------------------------------ failure

    private Outcome onFailure(Order order, PaymentResult r) {
        if (order == null) {
            log.info("Payment {} failed for an order this service does not know ({}): nothing to do",
                    r.paymentId(), r.orderId());
            return Outcome.IGNORED;
        }
        if (order.getStatus() != OrderStatus.PendingPayment) {
            // already failed, cancelled or paid: this result changes nothing and no money was collected
            log.info("Payment {} failed for order {} that is {}: ignored", r.paymentId(), order.getId(),
                    order.getStatus());
            return Outcome.IGNORED;
        }

        String reason = reasonOf(r);
        order.moveTo(OrderStatus.PaymentFailed, OrderSource.Payment, clock.instant());
        orders.saveAndFlush(order);

        history.save(OrderStatusHistory.of(order.getId(), OrderStatus.PendingPayment, OrderStatus.PaymentFailed,
                OrderSource.Payment, null, reason, Correlation.currentId()));
        outbox.publish("Order", order.getId(), OrderEventPayloads.version(order), "OrderPaymentFailed",
                OrderEventPayloads.paymentFailed(order, r.paymentId(), r.failureCode(), reason));
        return Outcome.PAYMENT_FAILED_RECORDED;
    }

    private static String reasonOf(PaymentResult r) {
        String reason = r.failureMessage() != null ? r.failureMessage()
                : r.failureCode() != null ? r.failureCode() : "Payment failed";
        return reason.length() <= MAX_REASON ? reason : reason.substring(0, MAX_REASON);
    }
}