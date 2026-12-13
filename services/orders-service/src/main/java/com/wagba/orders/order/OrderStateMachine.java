package com.wagba.orders.order;

import com.wagba.orders.common.IllegalOrderTransitionException;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The one rulebook for order statuses: every allowed move and who may make it. Anything else is refused. */
public final class OrderStateMachine {

    private record Rule(OrderStatus from, OrderStatus to, Set<OrderSource> by) {
    }

    private static final List<Rule> RULES = List.of(
            rule(OrderStatus.PendingPayment, OrderStatus.AwaitingRestaurantAcceptance, OrderSource.Payment),
            rule(OrderStatus.PendingPayment, OrderStatus.PaymentFailed, OrderSource.Payment),
            rule(OrderStatus.PendingPayment, OrderStatus.Cancelled,
                    OrderSource.Customer, OrderSource.Admin, OrderSource.System),

            // a failed payment may be retried, or the order given up
            rule(OrderStatus.PaymentFailed, OrderStatus.PendingPayment, OrderSource.Customer, OrderSource.Payment),
            rule(OrderStatus.PaymentFailed, OrderStatus.Cancelled,
                    OrderSource.Customer, OrderSource.Admin, OrderSource.System),

            rule(OrderStatus.AwaitingRestaurantAcceptance, OrderStatus.Accepted, OrderSource.Restaurant),
            rule(OrderStatus.AwaitingRestaurantAcceptance, OrderStatus.Rejected, OrderSource.Restaurant),
            rule(OrderStatus.AwaitingRestaurantAcceptance, OrderStatus.Cancelled,
                    OrderSource.Customer, OrderSource.Admin),

            rule(OrderStatus.Accepted, OrderStatus.Preparing, OrderSource.Restaurant),
            rule(OrderStatus.Preparing, OrderStatus.Ready, OrderSource.Restaurant),
            rule(OrderStatus.Ready, OrderStatus.Completed, OrderSource.Restaurant));

    private OrderStateMachine() {
    }

    private static Rule rule(OrderStatus from, OrderStatus to, OrderSource... by) {
        return new Rule(from, to, EnumSet.copyOf(Arrays.asList(by)));
    }

    public static boolean canMove(OrderStatus from, OrderStatus to, OrderSource by) {
        return RULES.stream().anyMatch(r -> r.from() == from && r.to() == to && r.by().contains(by));
    }

    public static void requireMove(OrderStatus from, OrderStatus to, OrderSource by) {
        if (!canMove(from, to, by)) {
            throw new IllegalOrderTransitionException("An order that is " + from + " cannot be moved to " + to);
        }
    }

    /** Where an order can go from this status (by anybody). */
    public static Set<OrderStatus> nextStatuses(OrderStatus from) {
        Set<OrderStatus> next = EnumSet.noneOf(OrderStatus.class);
        for (Rule r : RULES) {
            if (r.from() == from) {
                next.add(r.to());
            }
        }
        return next;
    }
}