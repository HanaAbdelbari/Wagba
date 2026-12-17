package com.wagba.orders.order.dto;

import java.util.List;
import java.util.UUID;

/** Everything about an order, for the SuperAdmin: the customer, the version and who made every move. */
public record AdminOrderResponse(UUID customerId, Integer version, OrderResponse order,
                                 List<AdminTimelineEntryResponse> timeline) {
}