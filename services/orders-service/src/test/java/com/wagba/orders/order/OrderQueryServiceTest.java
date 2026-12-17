package com.wagba.orders.order;

import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.common.PageResponse;
import com.wagba.orders.order.dto.AdminOrderResponse;
import com.wagba.orders.order.dto.OrderSummaryResponse;
import com.wagba.orders.order.dto.TimelineEntryResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderQueryServiceTest {

    @Mock
    OrderRepository orders;
    @Mock
    OrderItemRepository items;
    @Mock
    OrderStatusHistoryRepository history;
    @Mock
    OrderDetailsLoader loader;

    OrderQueryService service;

    final UUID customer = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new OrderQueryService(orders, items, history, loader);
    }

    private Order order(UUID id, OrderStatus status) {
        Order o = new Order();
        o.setId(id);
        o.setCustomerId(customer);
        o.setRestaurantId(UUID.randomUUID());
        o.setRestaurantName("Pizza House");
        o.setCurrency("EGP");
        o.setTotalMinor(36500);
        o.setPaymentExpiresAt(Instant.parse("2026-12-16T10:15:00Z"));
        o.setCreatedAt(Instant.parse("2026-12-16T10:00:00Z"));
        ReflectionTestUtils.setField(o, "status", status);
        ReflectionTestUtils.setField(o, "orderNumber", 100001L);
        return o;
    }

    private OrderItem line(UUID orderId, int number, String name, int quantity) {
        OrderItem i = new OrderItem();
        i.setOrderId(orderId);
        i.setLineNumber(number);
        i.setItemName(name);
        i.setQuantity(quantity);
        return i;
    }

    private OrderStatusHistory move(UUID orderId, OrderStatus from, OrderStatus to, OrderSource source,
                                    UUID actor, String reason) {
        OrderStatusHistory h = OrderStatusHistory.of(orderId, from, to, source, actor, reason, UUID.randomUUID());
        h.setCreatedAt(Instant.parse("2026-12-16T10:05:00Z"));
        return h;
    }

    @Test
    void theSummary_countsPieces_previewsThreeNames_andShowsTheDeadlineOnlyWhileUnpaid() {
        UUID pendingId = UUID.randomUUID();
        UUID cancelledId = UUID.randomUUID();
        when(orders.findAll(ArgumentMatchers.<Specification<Order>>any(), any(Pageable.class))).thenReturn(
                new PageImpl<>(List.of(order(pendingId, OrderStatus.PendingPayment),
                        order(cancelledId, OrderStatus.Cancelled)), PageRequest.of(0, 20), 2));
        when(items.findByOrderIdInOrderByOrderIdAscLineNumberAsc(any())).thenReturn(List.of(
                line(pendingId, 1, "Margherita", 2), line(pendingId, 2, "Cola", 1),
                line(pendingId, 3, "Fries", 1), line(pendingId, 4, "Salad", 3),
                line(cancelledId, 1, "Cola", 1)));

        PageResponse<OrderSummaryResponse> page = service.listMine(customer, null, 0, 20);

        assertThat(page.totalElements()).isEqualTo(2);
        OrderSummaryResponse pending = page.content().get(0);
        assertThat(pending.itemCount()).isEqualTo(7);                                    // 2 + 1 + 1 + 3
        assertThat(pending.itemPreview()).containsExactly("Margherita", "Cola", "Fries"); // only the first three
        assertThat(pending.paymentExpiresAt()).isEqualTo(Instant.parse("2026-12-16T10:15:00Z"));
        assertThat(pending.orderNumber()).isEqualTo(100001L);

        OrderSummaryResponse cancelled = page.content().get(1);
        assertThat(cancelled.itemCount()).isEqualTo(1);
        assertThat(cancelled.paymentExpiresAt()).isNull();                               // nothing left to pay
    }

    @Test
    void anEmptyPage_doesNotAskForLines() {
        when(orders.findAll(ArgumentMatchers.<Specification<Order>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(service.listMine(customer, null, 0, 20).content()).isEmpty();
        verifyNoInteractions(items);
    }

    @Test
    void anOrderOfSomebodyElse_isNotFound_forDetailsAndTimeline() {
        UUID id = UUID.randomUUID();
        when(orders.findByIdAndCustomerId(id, customer)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMine(customer, id)).isInstanceOf(OrderNotFoundException.class);
        assertThatThrownBy(() -> service.timelineOfMine(customer, id)).isInstanceOf(OrderNotFoundException.class);
        verifyNoInteractions(loader, history);
    }

    @Test
    void theCustomersTimeline_showsEveryMoveWithoutWhoMadeIt() {
        UUID id = UUID.randomUUID();
        when(orders.findByIdAndCustomerId(id, customer)).thenReturn(Optional.of(order(id, OrderStatus.Cancelled)));
        when(history.findByOrderIdOrderByCreatedAtAsc(id)).thenReturn(List.of(
                move(id, null, OrderStatus.PendingPayment, OrderSource.Customer, customer, null),
                move(id, OrderStatus.PendingPayment, OrderStatus.Cancelled, OrderSource.System, null,
                        "Payment window expired")));

        List<TimelineEntryResponse> timeline = service.timelineOfMine(customer, id);

        assertThat(timeline).hasSize(2);
        assertThat(timeline.get(0).fromStatus()).isNull();
        assertThat(timeline.get(0).toStatus()).isEqualTo(OrderStatus.PendingPayment);
        assertThat(timeline.get(1).source()).isEqualTo(OrderSource.System);
        assertThat(timeline.get(1).reason()).isEqualTo("Payment window expired");
    }

    @Test
    void anAdminSeesAnyOrder_withItsCustomer_itsVersion_andWhoMadeEveryMove() {
        UUID id = UUID.randomUUID();
        Order o = order(id, OrderStatus.Cancelled);
        o.setVersion(3);
        when(orders.findById(id)).thenReturn(Optional.of(o));
        when(loader.load(o)).thenReturn(new OrderDetails(o, List.of(), List.of()));
        when(history.findByOrderIdOrderByCreatedAtAsc(id)).thenReturn(List.of(
                move(id, null, OrderStatus.PendingPayment, OrderSource.Customer, customer, null),
                move(id, OrderStatus.PendingPayment, OrderStatus.Cancelled, OrderSource.Admin, admin, "Fraud check")));

        AdminOrderResponse response = service.getForAdmin(id);

        assertThat(response.customerId()).isEqualTo(customer);
        assertThat(response.version()).isEqualTo(3);
        assertThat(response.order().id()).isEqualTo(id);
        assertThat(response.timeline()).hasSize(2);
        assertThat(response.timeline().get(1).actorUserId()).isEqualTo(admin);
        assertThat(response.timeline().get(1).reason()).isEqualTo("Fraud check");
    }

    @Test
    void aMissingOrder_isNotFoundForAnAdminToo() {
        UUID id = UUID.randomUUID();
        when(orders.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getForAdmin(id)).isInstanceOf(OrderNotFoundException.class);
    }
}