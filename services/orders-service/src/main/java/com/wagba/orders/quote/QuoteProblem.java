package com.wagba.orders.quote;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

/** One reason restaurant-portal refused the quote. lineIndex is the zero-based position in the request. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QuoteProblem(String code, String message, Integer lineIndex,
                           UUID itemId, UUID groupId, UUID optionId) {
}