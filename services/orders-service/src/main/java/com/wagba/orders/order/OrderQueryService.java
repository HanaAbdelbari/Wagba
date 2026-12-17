package com.wagba.orders.order;

import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.common.PageResponse;
import com.wagba.orders.order.dto.AdminOrderResponse;
import com.wagba.orders.order.dto.AdminOrderSummaryResponse;
import com.wagba.orders.order.dto.AdminTimelineEntryResponse;
import com.wagba.orders.order.dto.OrderResponse;
import com.wagba.orders.order.dto.OrderSummaryResponse;
import com.wagba.orders.order.dto.TimelineEntryResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderQueryService {

    private static final int CUSTOMER_MAX_PAGE_SIZE = 50;
    private static final int ADMIN_MAX_PAGE_SIZE = 100;

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderStatusHistoryRepository history;
    private final OrderDetailsLoader loader;

    // ----------------------------------------------------------------- customer

    @Transactional(readOnly = true)
    public PageResponse<OrderSummaryResponse> listMine(UUID customerId, OrderStatus status, int page, int size) {
        Page<Order> result = orders.findAll(OrderSpecifications.ofCustomer(customerId, status),
                Paging.newestFirst(page, size, CUSTOMER_MAX_PAGE_SIZE));

        // one query for the lines of the whole page, not one per order
        Map<UUID, List<OrderItem>> linesByOrder = linesOf(result.getContent());
        return PageResponse.from(result.map(o -> OrderSummaryResponse.from(o, linesByOrder.getOrDefault(o.getId(), List.of()))));
    }

    @Transactional(readOnly = true)
    public OrderResponse getMine(UUID customerId, UUID orderId) {
        return OrderResponse.from(loader.load(ownedBy(customerId, orderId)));
    }

    @Transactional(readOnly = true)
    public List<TimelineEntryResponse> timelineOfMine(UUID customerId, UUID orderId) {
        ownedBy(customerId, orderId);
        return history.findByOrderIdOrderByCreatedAtAsc(orderId).stream().map(TimelineEntryResponse::from).toList();
    }

    // -------------------------------------------------------------------- admin

    @Transactional(readOnly = true)
    public PageResponse<AdminOrderSummaryResponse> search(AdminOrderFilter filter, int page, int size) {
        return PageResponse.from(orders.findAll(OrderSpecifications.matching(filter),
                Paging.newestFirst(page, size, ADMIN_MAX_PAGE_SIZE)).map(AdminOrderSummaryResponse::from));
    }

    @Transactional(readOnly = true)
    public AdminOrderResponse getForAdmin(UUID orderId) {
        Order order = orders.findById(orderId).orElseThrow(OrderNotFoundException::new);
        List<AdminTimelineEntryResponse> timeline = history.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(AdminTimelineEntryResponse::from).toList();
        return new AdminOrderResponse(order.getCustomerId(), order.getVersion(),
                OrderResponse.from(loader.load(order)), timeline);
    }

    // ------------------------------------------------------------------ helpers

    /** Somebody else's order is reported exactly like a missing one. */
    private Order ownedBy(UUID customerId, UUID orderId) {
        return orders.findByIdAndCustomerId(orderId, customerId).orElseThrow(OrderNotFoundException::new);
    }

    private Map<UUID, List<OrderItem>> linesOf(List<Order> page) {
        if (page.isEmpty()) {
            return Map.of();
        }
        return items.findByOrderIdInOrderByOrderIdAscLineNumberAsc(page.stream().map(Order::getId).toList())
                .stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
    }
}