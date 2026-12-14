package com.wagba.orders.order;

import java.util.List;

/** An order with its lines and chosen options. */
public record OrderDetails(Order order, List<OrderItem> items, List<OrderItemOption> options) {
}