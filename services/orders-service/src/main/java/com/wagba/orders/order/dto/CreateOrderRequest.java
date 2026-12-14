package com.wagba.orders.order.dto;

import com.wagba.orders.common.InvalidRequestException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** What the customer chose. There are deliberately no prices and no names: they come from the catalog. */
public record CreateOrderRequest(

        @NotNull(message = "restaurantId is required")
        UUID restaurantId,

        @NotEmpty(message = "At least one item is required")
        @Size(max = 50, message = "At most 50 lines are allowed")
        @Valid
        List<Line> items,

        @NotNull(message = "deliveryAddress is required")
        @Valid
        Address deliveryAddress,

        @Size(max = 500, message = "Note must be at most 500 characters")
        String customerNote
) {

    public record Line(
            @NotNull(message = "itemId is required")
            UUID itemId,

            @NotNull(message = "quantity is required")
            @Min(value = 1, message = "quantity must be between 1 and 99")
            @Max(value = 99, message = "quantity must be between 1 and 99")
            Integer quantity,

            @Size(max = 30, message = "At most 30 options per line")
            List<@NotNull(message = "optionIds cannot contain null") UUID> optionIds
    ) {
    }

    public record Address(
            @NotBlank(message = "recipientName is required")
            @Size(max = 100, message = "recipientName must be at most 100 characters")
            String recipientName,

            @NotBlank(message = "phone is required")
            @Pattern(regexp = "^\\+?[0-9]{7,20}$", message = "Phone number is not valid")
            String phone,

            @NotBlank(message = "addressLine is required")
            @Size(max = 300, message = "addressLine must be at most 300 characters")
            String addressLine,

            @Size(max = 100, message = "city must be at most 100 characters")
            String city,

            @Size(max = 200, message = "notes must be at most 200 characters")
            String notes,

            @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
            @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
            @Digits(integer = 3, fraction = 6, message = "Latitude allows at most 6 decimal places")
            BigDecimal latitude,

            @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
            @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
            @Digits(integer = 3, fraction = 6, message = "Longitude allows at most 6 decimal places")
            BigDecimal longitude
    ) {
    }

    /** Trimmed strings, no null lists: the shape that is hashed and stored. */
    public CreateOrderRequest normalized() {
        List<Line> lines = items.stream()
                .map(l -> new Line(l.itemId(), l.quantity(), l.optionIds() == null ? List.of() : List.copyOf(l.optionIds())))
                .toList();
        Address a = deliveryAddress;
        return new CreateOrderRequest(restaurantId, lines,
                new Address(a.recipientName().trim(), a.phone(), a.addressLine().trim(),
                        blankToNull(a.city()), blankToNull(a.notes()), scale(a.latitude()), scale(a.longitude())),
                blankToNull(customerNote));
    }

    /** Rules bean validation cannot express. Call on the normalized request. */
    public void requireConsistent() {
        if ((deliveryAddress.latitude() == null) != (deliveryAddress.longitude() == null)) {
            throw new InvalidRequestException("Latitude and longitude must be provided together");
        }
        for (int i = 0; i < items.size(); i++) {
            List<UUID> ids = items.get(i).optionIds();
            if (new HashSet<>(ids).size() != ids.size()) {
                throw new InvalidRequestException("Line " + (i + 1) + " selects the same option more than once");
            }
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(6, RoundingMode.HALF_UP);
    }
}