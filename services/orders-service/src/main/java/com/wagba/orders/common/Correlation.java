package com.wagba.orders.common;

import org.slf4j.MDC;

import java.util.UUID;

public final class Correlation {

    private Correlation() {
    }

    /** The id of the current HTTP request, or null outside a request. */
    public static UUID currentId() {
        String id = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (id == null) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}