package com.wagba.orders.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectOrderRequest(
        @NotBlank(message = "A reason is required to reject an order")
        @Size(max = 300, message = "Reason must be at most 300 characters")
        String reason
) {
}