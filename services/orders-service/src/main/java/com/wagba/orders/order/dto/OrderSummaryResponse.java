package com.wagba.orders.order.dto;

import com.wagba.orders.order.Order;
import com.wagba.orders.order.OrderItem;
import com.wagba.orders.order.OrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One row of "my orders". No address and no phone: those are in the details only. */
public record OrderSummaryResponse(
        UUID id,
        Long orderNumber,
        OrderStatus status,
        UUID restaurantId,
        String restaurantName,
        String currency,
        long totalMinor,
        int itemCount,
        List<String> itemPreview,
        Instant paymentExpiresAt,
        Instant createdAt
) {
    private static final int PREVIEW_SIZE = 3;

    public static OrderSummaryResponse from(Order o, List<OrderItem> lines) {
        int count = lines.stream().mapToInt(OrderItem::getQuantity).sum();
        List<String> preview = lines.stream().map(OrderItem::getItemName).distinct().limit(PREVIEW_SIZE).toList();
        // the deadline only matters while the customer can still pay
        Instant deadline = o.getStatus() == OrderStatus.PendingPayment ? o.getPaymentExpiresAt() : null;
        return new OrderSummaryResponse(o.getId(), o.getOrderNumber(), o.getStatus(), o.getRestaurantId(),
                o.getRestaurantName(), o.getCurrency(), o.getTotalMinor(), count, preview, deadline, o.getCreatedAt());
    }
}