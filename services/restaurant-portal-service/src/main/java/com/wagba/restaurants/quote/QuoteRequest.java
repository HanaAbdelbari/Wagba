package com.wagba.restaurants.quote;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** What the customer picked. There are deliberately no prices or names here: they come from the database. */
//what i got from orders
public record QuoteRequest(

        @NotNull(message = "restaurantId is required")
        UUID restaurantId,

        @NotEmpty(message = "At least one item is required")
        @Size(max = 50, message = "At most 50 lines are allowed")
        @Valid
        List<Line> items
) {

    public record Line(

            @NotNull(message = "itemId is required")
            UUID itemId,

            @NotNull(message = "quantity is required")
            @Min(value = 1, message = "quantity must be between 1 and 99")
            @Max(value = 99, message = "quantity must be between 1 and 99")
            Integer quantity,

            /** The chosen options, one entry per choice. The group of each option is found by the server. */
            @Size(max = 30, message = "At most 30 options per line")
            List<@NotNull(message = "optionIds cannot contain null") UUID> optionIds
    ) {
    }
}