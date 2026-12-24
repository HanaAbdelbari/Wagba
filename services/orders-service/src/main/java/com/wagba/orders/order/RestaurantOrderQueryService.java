package com.wagba.orders.order;

import com.wagba.orders.common.OrderNotFoundException;
import com.wagba.orders.common.PageResponse;
import com.wagba.orders.directory.RestaurantAccess;
import com.wagba.orders.order.dto.OrderResponse;
import com.wagba.orders.order.dto.RestaurantOrderSummaryResponse;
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
public class RestaurantOrderQueryService {

    private static final int MAX_PAGE_SIZE = 50;

    private final RestaurantAccess access;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderDetailsLoader loader;

    @Transactional(readOnly = true)
    public PageResponse<RestaurantOrderSummaryResponse> list(UUID ownerId, UUID restaurantId, OrderStatus status,
                                                             int page, int size) {
        access.requireOwner(ownerId, restaurantId);

        Page<Order> result = orders.findAll(OrderSpecifications.forRestaurant(restaurantId, status),
                Paging.newestFirst(page, size, MAX_PAGE_SIZE));

        // one query for the lines of the whole page, not one per order
        Map<UUID, List<OrderItem>> lines = result.isEmpty() ? Map.of()
                : items.findByOrderIdInOrderByOrderIdAscLineNumberAsc(
                        result.getContent().stream().map(Order::getId).toList())
                .stream().collect(Collectors.groupingBy(OrderItem::getOrderId));

        return PageResponse.from(result.map(o ->
                RestaurantOrderSummaryResponse.from(o, lines.getOrDefault(o.getId(), List.of()))));
    }

    /** An unpaid order, an order of another restaurant and a missing order all answer "not found". */
    @Transactional(readOnly = true)
    public OrderResponse details(UUID ownerId, UUID orderId) {
        Order order = orders.findById(orderId).filter(o -> o.getPaidAt() != null)
                .orElseThrow(OrderNotFoundException::new);
        if (!access.owns(ownerId, order.getRestaurantId())) {
            throw new OrderNotFoundException();
        }
        return OrderResponse.from(loader.load(order));
    }
}