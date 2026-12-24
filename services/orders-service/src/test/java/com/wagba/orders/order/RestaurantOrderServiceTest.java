package com.wagba.orders.order;

import com.wagba.orders.common.IllegalOrderTransitionException;
import com.wagba.orders.common.InvalidRequestException;
import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.common.RestaurantNotActiveException;
import com.wagba.orders.directory.RestaurantAccess;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
class RestaurantOrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final Instant PAID_AT = NOW.minusSeconds(300);

    @Mock
    OrderRepository orders;
    @Mock
    RestaurantAccess access;
    @Mock
    OrderStatusHistoryRepository history;
    @Mock
    OutboxService outbox;
    @Mock
    OrderDetailsLoader loader;
    @Captor
    ArgumentCaptor<Map<String, Object>> payload;
    @Captor
    ArgumentCaptor<OrderStatusHistory> savedHistory;

    RestaurantOrderService service;

    final UUID owner = UUID.randomUUID();
    final UUID stranger = UUID.randomUUID();
    final UUID customer = UUID.randomUUID();
    final UUID restaurantId = UUID.randomUUID();
    final UUID orderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new RestaurantOrderService(orders, access, history, outbox, loader, Clock.fixed(NOW, ZoneOffset.UTC));
        lenient().when(access.owns(owner, restaurantId)).thenReturn(true);
        lenient().when(access.isActive(restaurantId)).thenReturn(true);
        lenient().when(orders.saveAndFlush(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(loader.load(any(Order.class)))
                .thenAnswer(inv -> new OrderDetails(inv.getArgument(0), List.of(), List.of()));
    }

    private Order order(OrderStatus status, boolean paid) {
        Order o = new Order();
        o.setId(orderId);
        o.setCustomerId(customer);
        o.setRestaurantId(restaurantId);
        o.setRestaurantName("Pizza House");
        o.setCurrency("EGP");
        o.setSubtotalMinor(15000);
        o.setDeliveryFeeMinor(1500);
        o.setTotalMinor(16500);
        ReflectionTestUtils.setField(o, "status", status);
        ReflectionTestUtils.setField(o, "paidAt", paid ? PAID_AT : null);
        ReflectionTestUtils.setField(o, "orderNumber", 100007L);
        lenient().when(orders.findById(orderId)).thenReturn(Optional.of(o));
        lenient().when(orders.findByIdForUpdate(orderId)).thenReturn(Optional.of(o));
        return o;
    }

    // ------------------------------------------------------------------ the steps

    @Test
    void accepting_movesTheOrder_recordsWhoDidIt_andPublishesTheEvent() {
        Order o = order(OrderStatus.AwaitingRestaurantAcceptance, true);

        service.accept(owner, orderId);

        assertThat(o.getStatus()).isEqualTo(OrderStatus.Accepted);
        assertThat(o.getPaidAt()).isEqualTo(PAID_AT);
        verify(history).save(savedHistory.capture());
        OrderStatusHistory h = savedHistory.getValue();
        assertThat(h.getFromStatus()).isEqualTo(OrderStatus.AwaitingRestaurantAcceptance);
        assertThat(h.getToStatus()).isEqualTo(OrderStatus.Accepted);
        assertThat(h.getSource()).isEqualTo(OrderSource.Restaurant);
        assertThat(h.getActorUserId()).isEqualTo(owner);
        assertThat(h.getReason()).isNull();
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderAccepted"), payload.capture());
        assertThat(payload.getValue()).containsEntry("changedBy", "Restaurant")
                .containsEntry("previousStatus", "AwaitingRestaurantAcceptance")
                .containsEntry("status", "Accepted")
                .containsEntry("customerId", customer.toString())
                .doesNotContainKey("refundAmountMinor");
    }

    @Test
    void rejecting_storesTheReason_andAsksForTheMoneyBack() {
        Order o = order(OrderStatus.AwaitingRestaurantAcceptance, true);

        service.reject(owner, orderId, "  We ran out of dough  ");

        assertThat(o.getStatus()).isEqualTo(OrderStatus.Rejected);
        assertThat(o.getCancellationReason()).isEqualTo("We ran out of dough");
        verify(history).save(savedHistory.capture());
        assertThat(savedHistory.getValue().getReason()).isEqualTo("We ran out of dough");
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderRejected"), payload.capture());
        assertThat(payload.getValue()).containsEntry("reason", "We ran out of dough")
                .containsEntry("paid", true).containsEntry("refundAmountMinor", 16500L);
    }

    @Test
    void eachStepOfThePreparation_movesTheOrderAndPublishesItsOwnEvent() {
        Order o = order(OrderStatus.Accepted, true);

        service.startPreparation(owner, orderId);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.Preparing);
        service.markReady(owner, orderId);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.Ready);
        service.complete(owner, orderId);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.Completed);

        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderPreparing"), any());
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderReady"), any());
        verify(outbox).publish(eq("Order"), eq(orderId), anyInt(), eq("OrderCompleted"), any());
        verify(history, times(3)).save(any(OrderStatusHistory.class));
    }

    @Test
    void repeatingTheSameAction_changesNothing_andPublishesNothing() {
        order(OrderStatus.Accepted, true);
        service.accept(owner, orderId);

        order(OrderStatus.Rejected, true);
        service.reject(owner, orderId, "Another reason");

        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history, outbox);
    }

    // ------------------------------------------------------------------- refusals

    @Test
    void anActionOutOfOrder_isRefused_withAMessageThatSaysWhatIsNeeded() {
        order(OrderStatus.AwaitingRestaurantAcceptance, true);
        assertThatThrownBy(() -> service.startPreparation(owner, orderId))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("accepted order");
        assertThatThrownBy(() -> service.markReady(owner, orderId))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("being prepared");
        assertThatThrownBy(() -> service.complete(owner, orderId))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("ready order");

        order(OrderStatus.Preparing, true);
        assertThatThrownBy(() -> service.accept(owner, orderId))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("waiting for the restaurant");
        assertThatThrownBy(() -> service.reject(owner, orderId, "Too late"))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("waiting for the restaurant");
        assertThatThrownBy(() -> service.complete(owner, orderId))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("ready order");

        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(history, outbox);
    }

    @Test
    void aFinishedOrder_cannotBeMovedAgain() {
        order(OrderStatus.Completed, true);
        assertThatThrownBy(() -> service.accept(owner, orderId)).isInstanceOf(IllegalOrderTransitionException.class);
        assertThatThrownBy(() -> service.startPreparation(owner, orderId)).isInstanceOf(IllegalOrderTransitionException.class);

        order(OrderStatus.Rejected, true);
        assertThatThrownBy(() -> service.complete(owner, orderId)).isInstanceOf(IllegalOrderTransitionException.class);
        verifyNoInteractions(history, outbox);
    }

    @Test
    void anOrderTheCustomerCancelled_cannotBeAcceptedOrRejected_andTheMessageSaysSo() {
        order(OrderStatus.Cancelled, true);

        assertThatThrownBy(() -> service.accept(owner, orderId))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("cancelled");
        assertThatThrownBy(() -> service.reject(owner, orderId, "Sorry"))
                .isInstanceOf(IllegalOrderTransitionException.class).hasMessageContaining("cancelled");
        verifyNoInteractions(history, outbox);
    }

    // ------------------------------------------------------------------- ownership

    @Test
    void anOrderOfARestaurantThatIsNotTheCallers_isNotFound_andNoLockIsTaken() {
        order(OrderStatus.AwaitingRestaurantAcceptance, true);
        when(access.owns(stranger, restaurantId)).thenReturn(false);

        assertThatThrownBy(() -> service.accept(stranger, orderId)).isInstanceOf(OrderNotFoundException.class);
        assertThatThrownBy(() -> service.reject(stranger, orderId, "x")).isInstanceOf(OrderNotFoundException.class);

        verify(orders, never()).findByIdForUpdate(any());
        verifyNoInteractions(history, outbox);
    }

    @Test
    void anUnpaidOrder_isNotFound_evenForItsOwnRestaurant() {
        order(OrderStatus.PendingPayment, false);

        assertThatThrownBy(() -> service.accept(owner, orderId)).isInstanceOf(OrderNotFoundException.class);
        verify(orders, never()).findByIdForUpdate(any());
    }

    @Test
    void aMissingOrder_isNotFound() {
        when(orders.findById(orderId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.accept(owner, orderId)).isInstanceOf(OrderNotFoundException.class);
    }

    // ------------------------------------------------------------------- inactive

    @Test
    void aRestaurantThatIsNotActive_cannotAccept_butCanStillRejectAndFinishWhatItStarted() {
        Order o = order(OrderStatus.AwaitingRestaurantAcceptance, true);
        when(access.isActive(restaurantId)).thenReturn(false);

        assertThatThrownBy(() -> service.accept(owner, orderId)).isInstanceOf(RestaurantNotActiveException.class);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.AwaitingRestaurantAcceptance);

        service.reject(owner, orderId, "We are closed");          // the customer gets the money back
        assertThat(o.getStatus()).isEqualTo(OrderStatus.Rejected);

        Order accepted = order(OrderStatus.Accepted, true);
        service.startPreparation(owner, orderId);                 // an accepted order can still be prepared
        assertThat(accepted.getStatus()).isEqualTo(OrderStatus.Preparing);
    }

    // ------------------------------------------------------------------- the reason

    @Test
    void rejectingWithoutAReason_isABadRequest_andTouchesNothing() {
        assertThatThrownBy(() -> service.reject(owner, orderId, null)).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.reject(owner, orderId, "   ")).isInstanceOf(InvalidRequestException.class);

        verifyNoInteractions(orders, history, outbox);
    }
}