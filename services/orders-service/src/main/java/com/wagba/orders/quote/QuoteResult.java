package com.wagba.orders.quote;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A priced snapshot from restaurant-portal. The order stores all of it: prices can change afterwards. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QuoteResult(
        UUID restaurantId,
        String restaurantName,
        String currency,
        List<Line> items,
        long subtotalMinor,
        Instant quotedAt
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Line(
            UUID itemId,
            String name,
            int quantity,
            long unitBasePriceMinor,
            List<Option> options,
            long optionsUnitTotalMinor,
            long unitPriceMinor,
            long lineTotalMinor,
            Integer itemVersion
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Option(UUID optionId, UUID groupId, String groupName, String name, long extraPriceMinor) {
    }
}