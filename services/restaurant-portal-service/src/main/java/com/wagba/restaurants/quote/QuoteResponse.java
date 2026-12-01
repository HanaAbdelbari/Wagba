package com.wagba.restaurants.quote;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A priced snapshot. Orders stores it: prices can change after this moment. */
public record QuoteResponse(
        UUID restaurantId,
        String restaurantName,
        String currency,
        List<QuoteLine> items,
        long subtotalMinor,
        Instant quotedAt
) {

    public record QuoteLine(
            UUID itemId,
            String name,
            int quantity,
            long unitBasePriceMinor,
            List<QuoteOption> options,
            long optionsUnitTotalMinor,
            long unitPriceMinor,
            long lineTotalMinor,
            Integer itemVersion
    ) {
    }

    public record QuoteOption(UUID optionId, UUID groupId, String groupName, String name, long extraPriceMinor) {
    }
}