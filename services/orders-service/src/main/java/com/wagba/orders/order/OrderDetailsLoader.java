package com.wagba.orders.order;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderDetailsLoader {

    private final OrderItemRepository items;
    private final OrderItemOptionRepository options;

    @Transactional(readOnly = true)
    public OrderDetails load(Order order) {
        List<OrderItem> lines = items.findByOrderIdOrderByLineNumberAsc(order.getId());
        List<UUID> ids = lines.stream().map(OrderItem::getId).toList();
        List<OrderItemOption> chosen = ids.isEmpty() ? List.of()
                : options.findByOrderItemIdInOrderByOrderItemIdAscPositionAsc(ids);
        return new OrderDetails(order, lines, chosen);
    }
}