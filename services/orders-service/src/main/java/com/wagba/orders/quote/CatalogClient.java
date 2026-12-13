package com.wagba.orders.quote;

public interface CatalogClient {

    /**
     * Asks the catalog to price the order.
     *
     * @throws QuoteRejectedException            the catalog refused (sold out item, closed restaurant, ...)
     * @throws QuoteRestaurantNotFoundException  there is no such restaurant
     * @throws CatalogUnavailableException       no trustworthy price could be obtained right now
     */
    QuoteResult quote(QuoteRequest request);
}