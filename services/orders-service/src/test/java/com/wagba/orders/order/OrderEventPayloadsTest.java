package com.wagba.orders.order;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrderEventPayloadsTest {

    private static Order order(OrderStatus status) {
        Order o = new Order();
        o.setId(UUID.randomUUID());
        o.setCustomerId(UUID.randomUUID());
        o.setRestaurantId(UUID.randomUUID());
        o.setRestaurantName("Pizza House");
        o.setCurrency("EGP");
        o.setTotalMinor(16500);
        o.setDeliveryAddress(Map.of("phone", "+201001112233", "addressLine", "1 Nile Street"));
        ReflectionTestUtils.setField(o, "status", status);
        ReflectionTestUtils.setField(o, "paidAt", Instant.parse("2026-12-21T10:00:00Z"));
        ReflectionTestUtils.setField(o, "orderNumber", 100009L);
        return o;
    }

    @Test
    void aStatusChange_carriesWhatNotificationsNeed_withoutPersonalData() {
        Order o = order(OrderStatus.Accepted);

        Map<String, Object> p = OrderEventPayloads.statusChanged(o, OrderStatus.AwaitingRestaurantAcceptance,
                OrderSource.Restaurant, null);

        assertThat(p).containsEntry("orderId", o.getId().toString())
                .containsEntry("orderNumber", 100009L)
                .containsEntry("customerId", o.getCustomerId().toString())
                .containsEntry("restaurantName", "Pizza House")
                .containsEntry("previousStatus", "AwaitingRestaurantAcceptance")
                .containsEntry("status", "Accepted")
                .containsEntry("changedBy", "Restaurant")
                .containsEntry("paid", true)
                .containsEntry("totalMinor", 16500L)
                .doesNotContainKey("refundAmountMinor");
        assertThat(p.toString()).doesNotContain("+201001112233").doesNotContain("Nile Street");
    }

    @Test
    void aRejection_asksForTheWholeAmountBack() {
        Order o = order(OrderStatus.Rejected);

        Map<String, Object> p = OrderEventPayloads.statusChanged(o, OrderStatus.AwaitingRestaurantAcceptance,
                OrderSource.Restaurant, "Out of dough");

        assertThat(p).containsEntry("status", "Rejected").containsEntry("reason", "Out of dough")
                .containsEntry("refundAmountMinor", 16500L);
    }

    @Test
    void aSimpleStep_hasNoReason() {
        Map<String, Object> p = OrderEventPayloads.statusChanged(order(OrderStatus.Ready), OrderStatus.Preparing,
                OrderSource.Restaurant, null);

        assertThat(p.get("reason")).isNull();
        assertThat(p).containsEntry("status", "Ready");
    }
}