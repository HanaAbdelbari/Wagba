package com.wagba.orders.order;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.time.Instant;

/** Event payloads hold strings, numbers and booleans only. No phone number and no address. */
public final class OrderEventPayloads {

    private OrderEventPayloads() {
    }

    public static int version(Order o) {
        return o.getVersion() == null ? 0 : o.getVersion();
    }

    public static Map<String, Object> created(OrderDetails d) {
        Order o = d.order();
        Map<UUID, List<OrderItemOption>> byItem = d.options().stream()
                .collect(Collectors.groupingBy(OrderItemOption::getOrderItemId));

        List<Map<String, Object>> lines = new ArrayList<>();
        for (OrderItem i : d.items()) {
            List<Map<String, Object>> options = new ArrayList<>();
            for (OrderItemOption x : byItem.getOrDefault(i.getId(), List.of())) {
                Map<String, Object> om = new LinkedHashMap<>();
                om.put("optionId", x.getCatalogOptionId().toString());
                om.put("groupName", x.getGroupName());
                om.put("name", x.getOptionName());
                om.put("extraPriceMinor", x.getExtraPriceMinor());
                options.add(om);
            }
            Map<String, Object> lm = new LinkedHashMap<>();
            lm.put("itemId", i.getCatalogItemId().toString());
            lm.put("name", i.getItemName());
            lm.put("quantity", i.getQuantity());
            lm.put("unitPriceMinor", i.getBaseUnitPriceMinor() + i.getOptionsUnitTotalMinor());
            lm.put("lineTotalMinor", i.getLineTotalMinor());
            lm.put("options", options);
            lines.add(lm);
        }

        Map<String, Object> p = new LinkedHashMap<>();
        p.put("orderId", o.getId().toString());
        p.put("orderNumber", o.getOrderNumber());
        p.put("customerId", o.getCustomerId().toString());
        p.put("restaurantId", o.getRestaurantId().toString());
        p.put("restaurantName", o.getRestaurantName());
        p.put("status", o.getStatus().name());
        p.put("currency", o.getCurrency());
        p.put("subtotalMinor", o.getSubtotalMinor());
        p.put("deliveryFeeMinor", o.getDeliveryFeeMinor());
        p.put("totalMinor", o.getTotalMinor());
        p.put("paymentExpiresAt", o.getPaymentExpiresAt().toString());
        p.put("items", lines);
        return p;
    }

    /** Tells Payments whether money was collected, so it can start the refund. */
    public static Map<String, Object> cancelled(Order o, OrderStatus previous, OrderSource by, String reason) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("orderId", o.getId().toString());
        p.put("orderNumber", o.getOrderNumber());
        p.put("customerId", o.getCustomerId().toString());
        p.put("restaurantId", o.getRestaurantId().toString());
        p.put("restaurantName", o.getRestaurantName());
        p.put("previousStatus", previous.name());
        p.put("status", o.getStatus().name());
        p.put("cancelledBy", by.name());
        p.put("reason", reason);
        p.put("paid", o.isPaid());
        p.put("paidAt", o.getPaidAt() == null ? null : o.getPaidAt().toString());
        p.put("currency", o.getCurrency());
        p.put("totalMinor", o.getTotalMinor());
        p.put("refundAmountMinor", o.isPaid() ? o.getTotalMinor() : 0L);
        return p;
    }

    /** For accepted, rejected, preparing, ready and completed. No phone and no address. */
    public static Map<String, Object> statusChanged(Order o, OrderStatus previous, OrderSource by, String reason) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("orderId", o.getId().toString());
        p.put("orderNumber", o.getOrderNumber());
        p.put("customerId", o.getCustomerId().toString());
        p.put("restaurantId", o.getRestaurantId().toString());
        p.put("restaurantName", o.getRestaurantName());
        p.put("previousStatus", previous.name());
        p.put("status", o.getStatus().name());
        p.put("changedBy", by.name());
        p.put("reason", reason);
        p.put("paid", o.isPaid());
        p.put("paidAt", o.getPaidAt() == null ? null : o.getPaidAt().toString());
        p.put("currency", o.getCurrency());
        p.put("totalMinor", o.getTotalMinor());
        if (o.getStatus() == OrderStatus.Rejected) {
            p.put("refundAmountMinor", o.isPaid() ? o.getTotalMinor() : 0L); // Payments starts the refund from this
        }
        return p;
    }
}