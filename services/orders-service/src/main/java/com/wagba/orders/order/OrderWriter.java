package com.wagba.orders.order;

import com.wagba.orders.common.Correlation;
import com.wagba.orders.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderWriter {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderItemOptionRepository options;
    private final OrderStatusHistoryRepository history;
    private final OutboxService outbox;

    /** The order, its lines, its first timeline row and its event are saved together or not at all. */
    @Transactional
    public OrderDetails persist(OrderFactory.Draft draft) {
        Order order = orders.saveAndFlush(draft.order());

        List<OrderItem> savedItems = new ArrayList<>();
        List<OrderItemOption> savedOptions = new ArrayList<>();
        for (OrderFactory.DraftLine line : draft.lines()) {
            line.item().setOrderId(order.getId());
            OrderItem item = items.save(line.item());
            savedItems.add(item);
            for (OrderItemOption option : line.options()) {
                option.setOrderItemId(item.getId());
                savedOptions.add(options.save(option));
            }
        }

        history.save(OrderStatusHistory.of(order.getId(), null, OrderStatus.PendingPayment, OrderSource.Customer,
                order.getCustomerId(), null, Correlation.currentId()));

        OrderDetails details = new OrderDetails(order, savedItems, savedOptions);
        outbox.publish("Order", order.getId(), OrderEventPayloads.version(order), "OrderCreated",
                OrderEventPayloads.created(details));
        return details;
    }
}