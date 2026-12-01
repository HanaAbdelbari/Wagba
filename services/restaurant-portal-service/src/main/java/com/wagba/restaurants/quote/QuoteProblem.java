package com.wagba.restaurants.quote;

import java.util.UUID;

/** One reason the quote was refused. lineIndex is the zero-based position in the request's items list. */
public record QuoteProblem(String code, String message, Integer lineIndex,
                           UUID itemId, UUID groupId, UUID optionId) {

    public static final String RESTAURANT_UNAVAILABLE = "RESTAURANT_UNAVAILABLE";
    public static final String RESTAURANT_NOT_ACCEPTING_ORDERS = "RESTAURANT_NOT_ACCEPTING_ORDERS";
    public static final String RESTAURANT_CLOSED = "RESTAURANT_CLOSED";
    public static final String ITEM_NOT_FOUND = "ITEM_NOT_FOUND";
    public static final String ITEM_UNAVAILABLE = "ITEM_UNAVAILABLE";
    public static final String OPTION_NOT_FOUND = "OPTION_NOT_FOUND";
    public static final String OPTION_SELECTION_TOO_FEW = "OPTION_SELECTION_TOO_FEW";
    public static final String OPTION_SELECTION_TOO_MANY = "OPTION_SELECTION_TOO_MANY";
    public static final String OPTION_GROUP_UNSATISFIABLE = "OPTION_GROUP_UNSATISFIABLE";

    static QuoteProblem forRestaurant(String code, String message) {
        return new QuoteProblem(code, message, null, null, null, null);
    }

    static QuoteProblem forItem(String code, String message, int lineIndex, UUID itemId) {
        return new QuoteProblem(code, message, lineIndex, itemId, null, null);
    }

    static QuoteProblem forGroup(String code, String message, int lineIndex, UUID itemId, UUID groupId) {
        return new QuoteProblem(code, message, lineIndex, itemId, groupId, null);
    }

    static QuoteProblem forOption(String code, String message, int lineIndex, UUID itemId, UUID optionId) {
        return new QuoteProblem(code, message, lineIndex, itemId, null, optionId);
    }
}