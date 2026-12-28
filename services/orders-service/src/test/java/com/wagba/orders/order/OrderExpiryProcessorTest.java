package com.wagba.orders.order;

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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderExpiryProcessorTest {

    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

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

    OrderExpiryProcessor processor;
    final UUID orderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        processor = new OrderExpiryProcessor(orders, history, outbox, Clock.fixed(NOW, ZoneOffset.UTC));
        lenient().when(orders.saveAndFlush(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Order order(OrderStatus status, Instant deadline) {
        Order o = new Order();
        o.setId(orderId);
        o.setCustomerId(UUID.randomUUID());
        o.setRestaurantId(UUID.randomUUID());
        o.setRestaurantName("Pizza House");
        o.setCurrency("EGP");
        o.setTotalMinor(16500);
        o.setPaymentExpiresAt(deadline);
        ReflectionTestUtils.setField(o, "status", status);
        ReflectionTestUtils.setField(o, "paidAt", status.requiresPayment() ? NOW.minusSeconds(900) : null);
        ReflectionTestUtils.setField(o, "orderNumber", 100007L);
        lenient().when(orders.findByIdForUpdate(orderId)).thenReturn(Optional.of(o));
        return o;
    }

    @Test
    void anUnpaidOrderPastItsDeadline_isCancelledBySystem_withTimelineAndEvent() {
        Order o = order(OrderStatus.PendingPayment, NOW.minusSeconds(60));

        assertThat(processor.expire(orderId)).isTrue();

        assertThat(o.getStatus()).isEqualTo(OrderStatus.Cancelled);
        assertThat(o.getCancellationReason()).isEqualTo("Payment window expired");
        assertThat(o.isPaid()).isFalse();
        verify(orders).findByIdForUpdate(orderId); // the row is locked before anything is decided

        verify(history).save(savedHistory.capture());
        OrderStatusHistory h = savedHistory.getValue();
        assertThat(h.getFromStatus()).isEqualTo(OrderStatus.PendingPayment);
        assertThat(h.getToStatus()).isEqualTo(OrderStatus.Cancelled);
        assertThat(h.getSource()).isEqualTo(OrderSource.System);
        assertThat(h.getActorUserId()).isNull();
        assertThat(h.getReason()).isEqualTo("Payment window expired");

        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderCancelled"), payload.capture());
        assertThat(payload.getValue()).containsEntry("cancelledBy", "System")
                .containsEntry("paid", false).containsEntry("refundAmountMinor", 0L)
                .containsEntry("previousStatus", "PendingPayment").containsEntry("status", "Cancelled")
                .containsEntry("reason", "Payment window expired");
    }

    @Test
    void aDeadlineThatIsExactlyNow_hasExpired() {
        order(OrderStatus.PendingPayment, NOW);

        assertThat(processor.expire(orderId)).isTrue();
    }

    @Test
    void anOrderWhoseWindowIsStillOpen_isLeftAlone() {
        Order o = order(OrderStatus.PendingPayment, NOW.plusSeconds(1));

        assertThat(processor.expire(orderId)).isFalse();

        assertThat(o.getStatus()).isEqualTo(OrderStatus.PendingPayment);
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history, outbox);
    }

    @Test
    void anOrderThatIsNoLongerWaitingForPayment_isLeftAlone_evenWithAnExpiredDeadline() {
        // a payment result or a cancel got in between the search and the lock
        for (OrderStatus other : OrderStatus.values()) {
            if (other == OrderStatus.PendingPayment) {
                continue;
            }
            Order o = order(other, NOW.minusSeconds(3600));

            assertThat(processor.expire(orderId)).as(other.name()).isFalse();
            assertThat(o.getStatus()).isEqualTo(other);
        }
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history, outbox);
    }

    @Test
    void anOrderThatVanished_isSkipped() {
        when(orders.findByIdForUpdate(orderId)).thenReturn(Optional.empty());

        assertThat(processor.expire(orderId)).isFalse();

        verifyNoInteractions(history, outbox);
    }
}