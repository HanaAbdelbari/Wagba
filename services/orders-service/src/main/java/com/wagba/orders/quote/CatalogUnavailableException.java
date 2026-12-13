package com.wagba.orders.quote;

/** We could not get a trustworthy price right now. Nothing the customer sent is wrong: they may try again. */
public class CatalogUnavailableException extends RuntimeException {

    public CatalogUnavailableException(String message) {
        super(message);
    }

    public CatalogUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}