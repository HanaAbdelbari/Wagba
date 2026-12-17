package com.wagba.orders.order;

import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.UUID;

public final class OrderSpecifications {

    private OrderSpecifications() {
    }

    /** The orders of one customer, optionally in one status. */
    public static Specification<Order> ofCustomer(UUID customerId, OrderStatus status) {
        Specification<Order> spec = (root, q, cb) -> cb.equal(root.get("customerId"), customerId);
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        }
        return spec;
    }

    public static Specification<Order> matching(AdminOrderFilter f) {
        Specification<Order> spec = (root, q, cb) -> cb.conjunction();
        if (f.status() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), f.status()));
        }
        if (f.restaurantId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("restaurantId"), f.restaurantId()));
        }
        if (f.customerId() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("customerId"), f.customerId()));
        }
        if (f.orderNumber() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("orderNumber"), f.orderNumber()));
        }
        Instant from = f.fromInstant();
        if (from != null) {
            spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.<Instant>get("createdAt"), from));
        }
        Instant before = f.toExclusive();
        if (before != null) {
            spec = spec.and((root, q, cb) -> cb.lessThan(root.<Instant>get("createdAt"), before));
        }
        return spec;
    }
}