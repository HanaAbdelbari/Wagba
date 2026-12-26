package com.wagba.orders.messaging;

import com.wagba.orders.messaging.PaymentResultHandler.Outcome;
import com.wagba.orders.order.Order;
import com.wagba.orders.order.OrderRepository;
import com.wagba.orders.order.OrderSource;
import com.wagba.orders.order.OrderStatus;
import com.wagba.orders.order.OrderStatusHistory;
import com.wagba.orders.order.OrderStatusHistoryRepository;
import com.wagba.orders.outbox.OutboxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentResultHandlerTest {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final long TOTAL = 16500;

    @Mock
    ProcessedMessageRepository processedMessages;
    @Mock
    OrderRepository orders;
    @Mock
    OrderStatusHistoryRepository history;
    @Mock
    OutboxService outbox;
    @Captor
    ArgumentCaptor<Map<String, Object>> payload;
    @Captor
    ArgumentCaptor<OrderStatusHistory> savedHistory;

    PaymentResultHandler handler;

    final UUID orderId = UUID.randomUUID();
    final UUID paymentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        handler = new PaymentResultHandler(processedMessages, orders, history, outbox, Clock.fixed(NOW, ZoneOffset.UTC));
        lenient().when(processedMessages.insertIfAbsent(eq(PaymentResultHandler.CONSUMER_NAME), any())).thenReturn(1);
        lenient().when(orders.saveAndFlush(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Order order(OrderStatus status, boolean paid) {
        Order o = new Order();
        o.setId(orderId);
        o.setCustomerId(UUID.randomUUID());
        o.setRestaurantId(UUID.randomUUID());
        o.setRestaurantName("Pizza House");
        o.setCurrency("EGP");
        o.setSubtotalMinor(15000);
        o.setDeliveryFeeMinor(1500);
        o.setTotalMinor(TOTAL);
        o.setPaymentExpiresAt(NOW.plusSeconds(600));
        ReflectionTestUtils.setField(o, "status", status);
        ReflectionTestUtils.setField(o, "paidAt", paid ? NOW.minusSeconds(300) : null);
        ReflectionTestUtils.setField(o, "orderNumber", 100007L);
        lenient().when(orders.findByIdForUpdate(orderId)).thenReturn(Optional.of(o));
        return o;
    }

    private PaymentResult paid(long amount, String currency) {
        return new PaymentResult(UUID.randomUUID(), PaymentResult.Type.SUCCEEDED, orderId, paymentId, amount,
                currency, null, null, null);
    }

    private PaymentResult paid() {
        return paid(TOTAL, "EGP");
    }

    private PaymentResult failed(String code, String message) {
        return new PaymentResult(UUID.randomUUID(), PaymentResult.Type.FAILED, orderId, paymentId, null, null,
                code, message, null);
    }

    // -------------------------------------------------------------------- success

    @Test
    void anEventThatWasAlreadyProcessed_isIgnoredCompletely() {
        PaymentResult r = paid();
        when(processedMessages.insertIfAbsent(PaymentResultHandler.CONSUMER_NAME, r.eventId())).thenReturn(0);

        assertThat(handler.handle(r)).isEqualTo(Outcome.DUPLICATE);

        verifyNoInteractions(orders, history, outbox);
    }

    @Test
    void aSuccessfulPayment_confirmsTheOrder_andPublishesOrderConfirmed() {
        Order o = order(OrderStatus.PendingPayment, false);

        assertThat(handler.handle(paid())).isEqualTo(Outcome.CONFIRMED);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.AwaitingRestaurantAcceptance);
        assertThat(o.getPaidAt()).isEqualTo(NOW);
        verify(history).save(savedHistory.capture());
        OrderStatusHistory h = savedHistory.getValue();
        assertThat(h.getFromStatus()).isEqualTo(OrderStatus.PendingPayment);
        assertThat(h.getToStatus()).isEqualTo(OrderStatus.AwaitingRestaurantAcceptance);
        assertThat(h.getSource()).isEqualTo(OrderSource.Payment);
        assertThat(h.getActorUserId()).isNull();
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderConfirmed"), payload.capture());
        assertThat(payload.getValue()).containsEntry("previousStatus", "PendingPayment")
                .containsEntry("status", "AwaitingRestaurantAcceptance")
                .containsEntry("paymentId", paymentId.toString())
                .containsEntry("totalMinor", TOTAL)
                .containsEntry("paidAt", NOW.toString());
    }

    @Test
    void aSuccessAfterAFailedAttempt_showsBothStepsInTheTimeline_butPublishesOneEvent() {
        Order o = order(OrderStatus.PaymentFailed, false);

        assertThat(handler.handle(paid())).isEqualTo(Outcome.CONFIRMED);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.AwaitingRestaurantAcceptance);
        verify(history, times(2)).save(savedHistory.capture());
        List<OrderStatusHistory> rows = savedHistory.getAllValues();
        assertThat(rows.get(0).getFromStatus()).isEqualTo(OrderStatus.PaymentFailed);
        assertThat(rows.get(0).getToStatus()).isEqualTo(OrderStatus.PendingPayment);
        assertThat(rows.get(1).getFromStatus()).isEqualTo(OrderStatus.PendingPayment);
        assertThat(rows.get(1).getToStatus()).isEqualTo(OrderStatus.AwaitingRestaurantAcceptance);
        verify(outbox, times(1)).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderConfirmed"), payload.capture());
        assertThat(payload.getValue()).containsEntry("previousStatus", "PaymentFailed");
    }

    @Test
    void aPaymentOfTheWrongAmountOrCurrency_isNotAccepted_andIsPaidBack() {
        for (PaymentResult wrong : List.of(paid(TOTAL - 1, "EGP"), paid(TOTAL, "USD"))) {
            Order o = order(OrderStatus.PendingPayment, false);

            assertThat(handler.handle(wrong)).isEqualTo(Outcome.REFUND_REQUESTED);

            assertThat(o.getStatus()).isEqualTo(OrderStatus.PendingPayment); // the order is left as it was
            assertThat(o.isPaid()).isFalse();
        }
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history);
        verify(outbox, times(2)).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderRefundRequested"), payload.capture());
        assertThat(payload.getAllValues().get(0)).containsEntry("amountMinor", TOTAL - 1)
                .containsEntry("currency", "EGP");
        assertThat(payload.getAllValues().get(0).get("reason").toString()).contains("does not match");
        assertThat(payload.getAllValues().get(1)).containsEntry("currency", "USD");
    }

    @Test
    void aPaymentThatArrivesAfterTheCancellation_doesNotReopenTheOrder_andIsPaidBack() {
        Order o = order(OrderStatus.Cancelled, false);

        assertThat(handler.handle(paid())).isEqualTo(Outcome.REFUND_REQUESTED);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.Cancelled);
        assertThat(o.isPaid()).isFalse();
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history);
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderRefundRequested"), payload.capture());
        assertThat(payload.getValue()).containsEntry("orderId", orderId.toString())
                .containsEntry("paymentId", paymentId.toString())
                .containsEntry("amountMinor", TOTAL).containsEntry("currency", "EGP")
                .containsEntry("orderStatus", "Cancelled").containsEntry("orderNumber", 100007L);
        assertThat(payload.getValue().get("reason").toString()).contains("after the order was cancelled");
    }

    @Test
    void aSecondSuccessForAnOrderThatIsAlreadyPaid_isIgnored() {
        for (OrderStatus paidStatus : List.of(OrderStatus.AwaitingRestaurantAcceptance, OrderStatus.Rejected,
                OrderStatus.Accepted, OrderStatus.Preparing, OrderStatus.Ready, OrderStatus.Completed)) {
            order(paidStatus, true);

            assertThat(handler.handle(paid())).as(paidStatus.name()).isEqualTo(Outcome.IGNORED);
        }
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history, outbox);
    }

    @Test
    void aSuccessForAnOrderNobodyKnows_isPaidBack() {
        when(orders.findByIdForUpdate(orderId)).thenReturn(Optional.empty());

        assertThat(handler.handle(paid())).isEqualTo(Outcome.REFUND_REQUESTED);

        verify(outbox).publish(eq("Order"), eq(orderId), eq(0), eq("OrderRefundRequested"), payload.capture());
        assertThat(payload.getValue()).containsEntry("amountMinor", TOTAL);
        assertThat(payload.getValue().get("customerId")).isNull();
        assertThat(payload.getValue().get("orderStatus")).isNull();
        verifyNoInteractions(history);
    }

    // -------------------------------------------------------------------- failure

    @Test
    void aFailedPayment_movesTheOrderToPaymentFailed_andTellsTheCustomerWhy() {
        Order o = order(OrderStatus.PendingPayment, false);

        assertThat(handler.handle(failed("CARD_DECLINED", "Your card was declined")))
                .isEqualTo(Outcome.PAYMENT_FAILED_RECORDED);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.PaymentFailed);
        assertThat(o.isPaid()).isFalse();
        verify(history).save(savedHistory.capture());
        assertThat(savedHistory.getValue().getFromStatus()).isEqualTo(OrderStatus.PendingPayment);
        assertThat(savedHistory.getValue().getToStatus()).isEqualTo(OrderStatus.PaymentFailed);
        assertThat(savedHistory.getValue().getSource()).isEqualTo(OrderSource.Payment);
        assertThat(savedHistory.getValue().getReason()).isEqualTo("Your card was declined");
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderPaymentFailed"), payload.capture());
        assertThat(payload.getValue()).containsEntry("failureCode", "CARD_DECLINED")
                .containsEntry("reason", "Your card was declined").containsEntry("status", "PaymentFailed")
                .containsEntry("paymentId", paymentId.toString());
    }

    @Test
    void theFailureReason_fallsBackToTheCode_thenToAGenericText() {
        order(OrderStatus.PendingPayment, false);
        handler.handle(failed("TIMEOUT", null));
        order(OrderStatus.PendingPayment, false);
        handler.handle(failed(null, null));

        verify(history, times(2)).save(savedHistory.capture());
        assertThat(savedHistory.getAllValues().get(0).getReason()).isEqualTo("TIMEOUT");
        assertThat(savedHistory.getAllValues().get(1).getReason()).isEqualTo("Payment failed");
    }

    @Test
    void aFailureForAnOrderThatIsNoLongerWaitingForPayment_changesNothing() {
        for (OrderStatus other : List.of(OrderStatus.PaymentFailed, OrderStatus.Cancelled,
                OrderStatus.AwaitingRestaurantAcceptance, OrderStatus.Accepted, OrderStatus.Completed)) {
            order(other, other != OrderStatus.PaymentFailed && other != OrderStatus.Cancelled);

            assertThat(handler.handle(failed("CARD_DECLINED", null))).as(other.name()).isEqualTo(Outcome.IGNORED);
        }
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history, outbox);
    }

    @Test
    void aFailureForAnOrderNobodyKnows_isIgnored() {
        when(orders.findByIdForUpdate(orderId)).thenReturn(Optional.empty());

        assertThat(handler.handle(failed("CARD_DECLINED", null))).isEqualTo(Outcome.IGNORED);

        verifyNoInteractions(history, outbox);
    }
}