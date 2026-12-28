package com.wagba.orders.order;

import com.wagba.orders.common.PageResponse;
import com.wagba.orders.order.dto.OrderResponse;
import com.wagba.orders.order.dto.RejectOrderRequest;
import com.wagba.orders.order.dto.RestaurantOrderSummaryResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The restaurant dashboard. RestaurantUser only (SecurityConfig); ownership is checked in the services. */
@RestController
@RequiredArgsConstructor
@Tag(name = "Restaurant dashboard")
public class RestaurantOrderController {

    private final RestaurantOrderQueryService queries;
    private final RestaurantOrderService actions;

    @GetMapping("/restaurants/{restaurantId}/orders")
    public PageResponse<RestaurantOrderSummaryResponse> list(@AuthenticationPrincipal Jwt jwt,
                                                             @PathVariable UUID restaurantId,
                                                             @RequestParam(required = false) OrderStatus status,
                                                             @RequestParam(defaultValue = "0") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return queries.list(ownerId(jwt), restaurantId, status, page, size);
    }

    @GetMapping("/restaurant/orders/{id}")
    public OrderResponse details(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return queries.details(ownerId(jwt), id);
    }

    @PostMapping("/restaurant/orders/{id}/accept")
    public OrderResponse accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return OrderResponse.from(actions.accept(ownerId(jwt), id));
    }

    @PostMapping("/restaurant/orders/{id}/reject")
    public OrderResponse reject(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                @Valid @RequestBody RejectOrderRequest request) {
        return OrderResponse.from(actions.reject(ownerId(jwt), id, request.reason()));
    }

    @PostMapping("/restaurant/orders/{id}/start-preparation")
    public OrderResponse startPreparation(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return OrderResponse.from(actions.startPreparation(ownerId(jwt), id));
    }

    @PostMapping("/restaurant/orders/{id}/mark-ready")
    public OrderResponse markReady(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return OrderResponse.from(actions.markReady(ownerId(jwt), id));
    }

    @PostMapping("/restaurant/orders/{id}/complete")
    public OrderResponse complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return OrderResponse.from(actions.complete(ownerId(jwt), id));
    }

    // the owner id always comes from the token, never from the URL or the body
    private static UUID ownerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}