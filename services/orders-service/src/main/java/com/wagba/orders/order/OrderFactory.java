package com.wagba.orders.order;

import com.wagba.orders.order.dto.CreateOrderRequest;
import com.wagba.orders.quote.QuoteProblem;
import com.wagba.orders.quote.QuoteRejectedException;
import com.wagba.orders.quote.QuoteResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Turns a request and the catalog's quote into an order ready to save. Pure: no database, no clock of its own. */
public final class OrderFactory {

    public record DraftLine(OrderItem item, List<OrderItemOption> options) {
    }

    public record Draft(Order order, List<DraftLine> lines) {
    }

    private OrderFactory() {
    }

    public static Draft build(UUID customerId, String idempotencyKey, String requestHash, CreateOrderRequest request,
                              QuoteResult quote, OrderSettings settings, Instant now) {
        long fee = settings.deliveryFeeMinor();
        if (fee > 0 && !quote.currency().equals(settings.deliveryFeeCurrency())) {
            throw new QuoteRejectedException(List.of(new QuoteProblem("CURRENCY_NOT_SUPPORTED",
                    "Orders in " + quote.currency() + " are not supported yet", null, null, null, null)));
        }

        Order order = new Order();
        order.setCustomerId(customerId);
        order.setRestaurantId(quote.restaurantId());
        order.setRestaurantName(quote.restaurantName());
        order.setCurrency(quote.currency());
        order.setSubtotalMinor(quote.subtotalMinor());
        order.setDeliveryFeeMinor(fee);
        order.setTotalMinor(Math.addExact(quote.subtotalMinor(), fee));
        order.setDeliveryAddress(addressSnapshot(request.deliveryAddress()));
        order.setCustomerNote(request.customerNote());
        order.setIdempotencyKey(idempotencyKey);
        order.setRequestHash(requestHash);
        order.setQuotedAt(quote.quotedAt());
        order.setPaymentExpiresAt(now.plus(settings.paymentWindowMinutes(), ChronoUnit.MINUTES));

        List<DraftLine> lines = new ArrayList<>();
        int lineNumber = 1;
        for (QuoteResult.Line q : quote.items()) {
            OrderItem item = new OrderItem();
            item.setLineNumber(lineNumber++);
            item.setCatalogItemId(q.itemId());
            item.setCatalogItemVersion(q.itemVersion());
            item.setItemName(q.name());
            item.setQuantity(q.quantity());
            item.setBaseUnitPriceMinor(q.unitBasePriceMinor());
            item.setOptionsUnitTotalMinor(q.optionsUnitTotalMinor());
            item.setLineTotalMinor(q.lineTotalMinor());

            List<OrderItemOption> options = new ArrayList<>();
            int position = 1;
            for (QuoteResult.Option o : q.options() == null ? List.<QuoteResult.Option>of() : q.options()) {
                OrderItemOption option = new OrderItemOption();
                option.setPosition(position++);
                option.setCatalogGroupId(o.groupId());
                option.setCatalogOptionId(o.optionId());
                option.setGroupName(o.groupName());
                option.setOptionName(o.name());
                option.setExtraPriceMinor(o.extraPriceMinor());
                options.add(option);
            }
            lines.add(new DraftLine(item, options));
        }
        return new Draft(order, lines);
    }

    private static Map<String, Object> addressSnapshot(CreateOrderRequest.Address a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("recipientName", a.recipientName());
        m.put("phone", a.phone());
        m.put("addressLine", a.addressLine());
        if (a.city() != null) {
            m.put("city", a.city());
        }
        if (a.notes() != null) {
            m.put("notes", a.notes());
        }
        if (a.latitude() != null) {
            m.put("latitude", a.latitude().doubleValue());
            m.put("longitude", a.longitude().doubleValue());
        }
        return m;
    }
}