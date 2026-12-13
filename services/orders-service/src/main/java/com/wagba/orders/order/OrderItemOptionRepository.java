package com.wagba.orders.order;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OrderItemOptionRepository extends JpaRepository<OrderItemOption, UUID> {

    List<OrderItemOption> findByOrderItemIdInOrderByOrderItemIdAscPositionAsc(Collection<UUID> orderItemIds);
}