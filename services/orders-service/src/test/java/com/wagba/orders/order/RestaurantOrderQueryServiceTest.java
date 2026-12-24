package com.wagba.orders.order;

import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.common.PageResponse;
import com.wagba.orders.common.RestaurantNotFoundException;
import com.wagba.orders.directory.RestaurantAccess;
import com.wagba.orders.order.dto.OrderResponse;
import com.wagba.orders.order.dto.RestaurantOrderSummaryResponse;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RestaurantOrderQueryServiceTest {

    @Mock
    RestaurantAccess access;
    @Mock
    OrderRepository orders;
    @Mock
    OrderItemRepository items;
    @Mock
    OrderDetailsLoader loader;

    RestaurantOrderQueryService service;

    final UUID owner = UUID.randomUUID();
    final UUID stranger = UUID.randomUUID();
    final UUID restaurantId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new RestaurantOrderQueryService(access, orders, items, loader);
    }

    private Order order(UUID id, boolean paid) {
        Order o = new Order();
        o.setId(id);
        o.setRestaurantId(restaurantId);
        o.setCurrency("EGP");
        o.setTotalMinor(16500);
        o.setDeliveryAddress(Map.of("recipientName", "Hana", "phone", "+201001112233"));
        o.setCreatedAt(Instant.parse("2026-12-21T09:00:00Z"));
        ReflectionTestUtils.setField(o, "status", paid ? OrderStatus.AwaitingRestaurantAcceptance : OrderStatus.PendingPayment);
        ReflectionTestUtils.setField(o, "paidAt", paid ? Instant.parse("2026-12-21T09:01:00Z") : null);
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

    @Test
    void aStrangerCannotListTheOrdersOfARestaurant() {
        doThrow(new RestaurantNotFoundException()).when(access).requireOwner(stranger, restaurantId);

        assertThatThrownBy(() -> service.list(stranger, restaurantId, null, 0, 20))
                .isInstanceOf(RestaurantNotFoundException.class);
        verifyNoInteractions(orders, items);
    }

    @Test
    void theOwnersList_isLightSummaries_withTheRecipientButNotTheAddress() {
        UUID id = UUID.randomUUID();
        when(orders.findAll(ArgumentMatchers.<Specification<Order>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(order(id, true)), PageRequest.of(0, 20), 1));
        when(items.findByOrderIdInOrderByOrderIdAscLineNumberAsc(any())).thenReturn(List.of(
                line(id, 1, "Margherita", 2), line(id, 2, "Cola", 1)));

        PageResponse<RestaurantOrderSummaryResponse> page = service.list(owner, restaurantId, null, 0, 20);

        assertThat(page.totalElements()).isEqualTo(1);
        RestaurantOrderSummaryResponse row = page.content().get(0);
        assertThat(row.recipientName()).isEqualTo("Hana");
        assertThat(row.itemCount()).isEqualTo(3);
        assertThat(row.itemPreview()).containsExactly("Margherita", "Cola");
        assertThat(row.orderNumber()).isEqualTo(100001L);
        assertThat(row.paidAt()).isNotNull();
    }

    @Test
    void anEmptyPage_doesNotAskForLines() {
        when(orders.findAll(ArgumentMatchers.<Specification<Order>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        assertThat(service.list(owner, restaurantId, null, 0, 20).content()).isEmpty();
        verifyNoInteractions(items);
    }

    @Test
    void theDetails_ofAPaidOrderOfTheOwnersRestaurant_areShown() {
        UUID id = UUID.randomUUID();
        Order o = order(id, true);
        when(orders.findById(id)).thenReturn(Optional.of(o));
        when(access.owns(owner, restaurantId)).thenReturn(true);
        when(loader.load(o)).thenReturn(new OrderDetails(o, List.of(), List.of()));

        OrderResponse details = service.details(owner, id);

        assertThat(details.id()).isEqualTo(id);
        assertThat(details.deliveryAddress()).containsEntry("phone", "+201001112233");
    }

    @Test
    void theDetails_ofAnUnpaidOrder_areNotFound() {
        UUID id = UUID.randomUUID();
        when(orders.findById(id)).thenReturn(Optional.of(order(id, false)));

        assertThatThrownBy(() -> service.details(owner, id)).isInstanceOf(OrderNotFoundException.class);
        verifyNoInteractions(loader);
    }

    @Test
    void theDetails_ofARestaurantThatIsNotTheCallers_areNotFound() {
        UUID id = UUID.randomUUID();
        when(orders.findById(id)).thenReturn(Optional.of(order(id, true)));
        when(access.owns(stranger, restaurantId)).thenReturn(false);

        assertThatThrownBy(() -> service.details(stranger, id)).isInstanceOf(OrderNotFoundException.class);
        verifyNoInteractions(loader);
    }
}