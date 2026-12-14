package com.wagba.orders.order;

import com.wagba.orders.order.dto.CreateOrderRequest;
import com.wagba.orders.order.dto.OrderResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderCreationService creation;

    /** 201 for a new order, 200 (with Idempotent-Replayed: true) when the same request was already placed. */
    @PostMapping
    public ResponseEntity<OrderResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                @RequestHeader("Idempotency-Key") String idempotencyKey,
                                                @Valid @RequestBody CreateOrderRequest request) {
        // the customer id always comes from the token, never from the body
        OrderCreationService.CreationResult result =
                creation.create(UUID.fromString(jwt.getSubject()), idempotencyKey, request);
        OrderResponse body = OrderResponse.from(result.details());

        if (result.created()) {
            return ResponseEntity.created(URI.create("/orders/" + body.id())).body(body);
        }
        return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body);
    }
}