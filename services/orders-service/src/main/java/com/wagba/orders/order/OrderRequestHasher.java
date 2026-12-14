package com.wagba.orders.order;

import com.wagba.orders.order.dto.CreateOrderRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Fingerprint of a NORMALIZED request, stored with the idempotency key.
 * Option order inside a line does not matter, line order does. Every field is length-prefixed,
 * so a different split of the same characters ("ab" + "c" or "a" + "bc") never gives the same hash.
 */
public final class OrderRequestHasher {

    private OrderRequestHasher() {
    }

    public static String hash(CreateOrderRequest r) {
        StringBuilder sb = new StringBuilder();
        field(sb, r.restaurantId());
        field(sb, r.customerNote());
        CreateOrderRequest.Address a = r.deliveryAddress();
        field(sb, a.recipientName());
        field(sb, a.phone());
        field(sb, a.addressLine());
        field(sb, a.city());
        field(sb, a.notes());
        field(sb, a.latitude());
        field(sb, a.longitude());
        field(sb, r.items().size());
        for (CreateOrderRequest.Line line : r.items()) {
            field(sb, line.itemId());
            field(sb, line.quantity());
            List<String> ids = line.optionIds().stream().map(UUID::toString).sorted().toList();
            field(sb, ids.size());
            ids.forEach(id -> field(sb, id));
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void field(StringBuilder sb, Object value) {
        String s = value == null ? "~" : "=" + value;
        sb.append(s.length()).append(':').append(s);
    }
}