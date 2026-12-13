package com.wagba.orders.order;

/** Who or what makes a change. Names must match the CHECK constraint on order_status_history.source. */
public enum OrderSource {
    Customer,
    Restaurant,
    Admin,
    Payment,
    System
}