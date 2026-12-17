package com.wagba.orders.order.dto;

import jakarta.validation.constraints.Size;

public record CancelOrderRequest(
        @Size(max = 300, message = "Reason must be at most 300 characters")
        String reason
) {
}