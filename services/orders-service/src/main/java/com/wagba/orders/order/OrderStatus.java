package com.wagba.orders.order;

/** Names must match the CHECK constraint on orders.status. */
public enum OrderStatus {
    PendingPayment,
    PaymentFailed,
    AwaitingRestaurantAcceptance,
    Rejected,
    Accepted,
    Preparing,
    Ready,
    Completed,
    Cancelled;

    /** Nothing can happen to the order after this. */
    public boolean isTerminal() {
        return this == Rejected || this == Completed || this == Cancelled;
    }

    /** The database requires paid_at in these statuses (ck_orders_paid). */
    public boolean requiresPayment() {
        return switch (this) {
            case AwaitingRestaurantAcceptance, Rejected, Accepted, Preparing, Ready, Completed -> true;
            default -> false;
        };
    }

    /** The database forbids paid_at in these statuses (ck_orders_unpaid). */
    public boolean forbidsPayment() {
        return this == PendingPayment || this == PaymentFailed;
    }
}