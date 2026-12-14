package com.wagba.orders.order.dto;

import com.wagba.orders.order.Order;
import com.wagba.orders.order.OrderDetails;
import com.wagba.orders.order.OrderItemOption;
import com.wagba.orders.order.OrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

public record OrderResponse(
        UUID id,
        Long orderNumber,
        OrderStatus status,
        UUID restaurantId,
        String restaurantName,
        String currency,
        List<Line> items,
        long subtotalMinor,
        long deliveryFeeMinor,
        long totalMinor,
        Map<String, Object> deliveryAddress,
        String customerNote,
        String cancellationReason,
        Instant paymentExpiresAt,
        Instant paidAt,
        Instant createdAt,
        Instant updatedAt
) {

    public record Line(UUID id, int lineNumber, UUID itemId, String name, int quantity, long unitBasePriceMinor,
                       List<Option> options, long optionsUnitTotalMinor, long unitPriceMinor, long lineTotalMinor) {
    }

    public record Option(UUID optionId, String groupName, String name, long extraPriceMinor) {
    }

    public static OrderResponse from(OrderDetails d) {
        Order o = d.order();
        Map<UUID, List<OrderItemOption>> byItem = d.options().stream()
                .collect(Collectors.groupingBy(OrderItemOption::getOrderItemId));

        List<Line> lines = d.items().stream().map(i -> new Line(i.getId(), i.getLineNumber(), i.getCatalogItemId(),
                i.getItemName(), i.getQuantity(), i.getBaseUnitPriceMinor(),
                byItem.getOrDefault(i.getId(), List.of()).stream()
                        .map(x -> new Option(x.getCatalogOptionId(), x.getGroupName(), x.getOptionName(),
                                x.getExtraPriceMinor()))
                        .toList(),
                i.getOptionsUnitTotalMinor(), i.getBaseUnitPriceMinor() + i.getOptionsUnitTotalMinor(),
                i.getLineTotalMinor())).toList();

        return new OrderResponse(o.getId(), o.getOrderNumber(), o.getStatus(), o.getRestaurantId(),
                o.getRestaurantName(), o.getCurrency(), lines, o.getSubtotalMinor(), o.getDeliveryFeeMinor(),
                o.getTotalMinor(), o.getDeliveryAddress(), o.getCustomerNote(), o.getCancellationReason(),
                o.getPaymentExpiresAt(), o.getPaidAt(), o.getCreatedAt(), o.getUpdatedAt());
    }
}