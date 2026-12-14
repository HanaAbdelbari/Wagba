package com.wagba.orders.order;

import com.wagba.orders.common.IdempotencyKeyReusedException;
import com.wagba.orders.common.InvalidRequestException;
import com.wagba.orders.order.dto.CreateOrderRequest;
import com.wagba.orders.quote.CatalogClient;
import com.wagba.orders.quote.QuoteRequest;
import com.wagba.orders.quote.QuoteResult;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Not transactional on purpose: the catalog is called over HTTP, and no database
 * transaction may stay open while we wait for another service.
 */
@Service
@RequiredArgsConstructor
public class OrderCreationService {

    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9._:-]{8,150}$");

    /** created is false when the request was a retry and the existing order is returned. */
    public record CreationResult(OrderDetails details, boolean created) {
    }

    private final OrderRepository orders;
    private final OrderDetailsLoader loader;
    private final OrderWriter writer;
    private final CatalogClient catalog;
    private final OrderSettings settings;
    private final Clock clock;

    public CreationResult create(UUID customerId, String rawKey, CreateOrderRequest raw) {
        String key = requireValidKey(rawKey);
        CreateOrderRequest request = raw.normalized();
        request.requireConsistent();
        String hash = OrderRequestHasher.hash(request);

        // a retry: answer with the order we already made, before spending a call on the catalog
        Optional<OrderDetails> existing = replayOf(customerId, key, hash);
        if (existing.isPresent()) {
            return new CreationResult(existing.get(), false);
        }

        QuoteResult quote = catalog.quote(toQuoteRequest(request));
        OrderFactory.Draft draft = OrderFactory.build(customerId, key, hash, request, quote, settings, clock.instant());

        try {
            return new CreationResult(writer.persist(draft), true);
        } catch (DataIntegrityViolationException e) {
            // a parallel request with the same key may have won the race: then ITS order is the answer
            Optional<OrderDetails> winner = replayOf(customerId, key, hash);
            if (winner.isPresent()) {
                return new CreationResult(winner.get(), false);
            }
            throw e; // something else is wrong: do not hide it
        }
    }

    private Optional<OrderDetails> replayOf(UUID customerId, String key, String hash) {
        Optional<Order> order = orders.findByCustomerIdAndIdempotencyKey(customerId, key);
        if (order.isEmpty()) {
            return Optional.empty();
        }
        if (!order.get().getRequestHash().equals(hash)) {
            throw new IdempotencyKeyReusedException();
        }
        return Optional.of(loader.load(order.get()));
    }

    private static QuoteRequest toQuoteRequest(CreateOrderRequest r) {
        return new QuoteRequest(r.restaurantId(), r.items().stream()
                .map(l -> new QuoteRequest.Line(l.itemId(), l.quantity(), l.optionIds()))
                .toList());
    }

    private static String requireValidKey(String key) {
        String trimmed = key == null ? "" : key.trim();
        if (!KEY.matcher(trimmed).matches()) {
            throw new InvalidRequestException(
                    "Idempotency-Key must be 8 to 150 characters: letters, digits, dot, dash, underscore or colon");
        }
        return trimmed;
    }
}