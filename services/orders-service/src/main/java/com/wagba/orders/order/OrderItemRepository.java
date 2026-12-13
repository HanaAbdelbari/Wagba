package com.wagba.orders.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {

    List<OrderItem> findByOrderIdOrderByLineNumberAsc(UUID orderId);

    /** For a page of orders: one query instead of one per order. */
    List<OrderItem> findByOrderIdInOrderByOrderIdAscLineNumberAsc(Collection<UUID> orderIds);
}