package com.wagba.orders.order;

import com.wagba.orders.common.PageResponse;
import com.wagba.orders.order.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Tag(name = "Orders (customer)")
public class OrderController {

    private final OrderCreationService creation;
    private final OrderQueryService queries;
    private final OrderCancellationService cancellation;

    /** 201 for a new order, 200 (with Idempotent-Replayed: true) when the same request was already placed. */
    @PostMapping
    @Operation(summary = "Place an order",
            description = "Prices come from the restaurant catalog, never from the request. Send a unique "
                    + "Idempotency-Key: a retry with the same key and body returns the same order (200, header "
                    + "Idempotent-Replayed), the same key with a different body is a 409.")
    public ResponseEntity<OrderResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                @Valid @RequestBody CreateOrderRequest request) {
        // the customer id always comes from the token, never from the body
        OrderCreationService.CreationResult result =
                creation.create(customerId(jwt), idempotencyKey, request);
        OrderResponse body = OrderResponse.from(result.details());

        if (result.created()) {
            return ResponseEntity.created(URI.create("/orders/" + body.id())).body(body);
        }
        return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body);
    }

    @GetMapping
    public PageResponse<OrderSummaryResponse> mine(@AuthenticationPrincipal Jwt jwt,
                                                   @RequestParam(required = false) OrderStatus status,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return queries.listMine(customerId(jwt), status, page, size);
    }

    @GetMapping("/{id}")
    public OrderResponse details(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return queries.getMine(customerId(jwt), id);
    }

    @GetMapping("/{id}/timeline")
    public List<TimelineEntryResponse> timeline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return queries.timelineOfMine(customerId(jwt), id);
    }

    /** The body is optional: an empty POST cancels without a reason. */
    @PostMapping("/{id}/cancel")
    public OrderResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                @Valid @RequestBody(required = false) CancelOrderRequest request) {
        return OrderResponse.from(
                cancellation.cancel(customerId(jwt), id, request == null ? null : request.reason()));
    }

    private static UUID customerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}