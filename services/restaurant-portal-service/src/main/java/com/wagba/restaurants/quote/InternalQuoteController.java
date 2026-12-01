package com.wagba.restaurants.quote;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by Orders Service only. Protected by the internal key (see SecurityConfig),
 * and it must never be routed through the API Gateway.
 */
@RestController
@RequestMapping("/internal/catalog")
@RequiredArgsConstructor
public class InternalQuoteController {

    private final QuoteService service;

    @PostMapping("/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request) {
        return service.quote(request);
    }
}