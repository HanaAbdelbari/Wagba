package com.wagba.orders.quote;

import com.wagba.orders.common.CorrelationIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Slf4j
public class RestaurantPortalCatalogClient implements CatalogClient {

    static final String INTERNAL_KEY_HEADER = "X-Internal-Key";
    private static final String PATH = "/internal/catalog/quote";
    private static final int MAX_BODY_BYTES = 1_000_000;

    private final RestClient restClient;
    private final JsonMapper jsonMapper;
    private final String apiKey;
    private final int maxAttempts;
    private final long[] backoffMs;
    private final CircuitBreaker breaker;

    public RestaurantPortalCatalogClient(RestaurantPortalProperties props, JsonMapper jsonMapper, Clock clock) {
        validate(props);
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(props.connectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(props.readTimeoutMs()));

        this.restClient = RestClient.builder().baseUrl(props.baseUrl()).requestFactory(factory).build();
        this.jsonMapper = jsonMapper;
        this.apiKey = props.apiKey();
        this.maxAttempts = props.maxAttempts();
        this.backoffMs = props.retryBackoffMs() == null ? new long[0] : props.retryBackoffMs();
        this.breaker = new CircuitBreaker(props.breakerFailureThreshold(),
                Duration.ofMillis(props.breakerOpenMs()), clock);
    }

    // ------------------------------------------------------------------ public

    @Override
    public QuoteResult quote(QuoteRequest request) {
        String json = jsonMapper.writeValueAsString(request); // before the breaker: a failure here is our own bug

        if (!breaker.tryAcquire()) {
            throw new CatalogUnavailableException("The price service is paused after repeated failures");
        }
        try {
            QuoteResult result = callWithRetries(json, request);
            breaker.recordSuccess();
            return result;
        } catch (QuoteRejectedException | QuoteRestaurantNotFoundException e) {
            breaker.recordSuccess(); // the service answered properly, it is healthy
            throw e;
        } catch (RuntimeException e) {
            breaker.recordFailure();
            throw e;
        }
    }

    CircuitBreaker.State breakerState() {
        return breaker.state();
    }

    // ----------------------------------------------------------------- retries

    /** Thrown inside this class only: the failure may go away by itself, so the call is worth repeating. */
    private static final class TemporaryFailure extends RuntimeException {
        TemporaryFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private record Answer(int status, byte[] body) {
    }

    private QuoteResult callWithRetries(String json, QuoteRequest request) {
        for (int attempt = 1; ; attempt++) {
            try {
                return interpret(send(json), request);
            } catch (TemporaryFailure e) {
                if (attempt >= maxAttempts) {
                    log.error("Price service still failing after {} attempts: {}", attempt, e.getMessage());
                    throw new CatalogUnavailableException("The price service is temporarily unavailable", e);
                }
                log.warn("Price service call failed (attempt {} of {}), retrying: {}", attempt, maxAttempts, e.getMessage());
                pause(backoffMs.length == 0 ? 0 : backoffMs[Math.min(attempt - 1, backoffMs.length - 1)]);
            }
        }
    }

    private static void pause(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CatalogUnavailableException("Interrupted while waiting to retry", e);
        }
    }

    // -------------------------------------------------------------------- HTTP

    private Answer send(String json) {
        try {
            return restClient.post().uri(PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(h -> {
                        h.set(INTERNAL_KEY_HEADER, apiKey);
                        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
                        if (correlationId != null) {
                            h.set(CorrelationIdFilter.HEADER, correlationId);
                        }
                    })
                    .body(json)
                    .exchange((req, res) -> new Answer(res.getStatusCode().value(), readBody(res.getBody())));
        } catch (RestClientException e) { // timeouts, refused connections, broken streams
            throw new TemporaryFailure("Could not reach the price service: " + e.getMessage(), e);
        }
    }

    private static byte[] readBody(InputStream in) throws IOException {
        return in == null ? new byte[0] : in.readNBytes(MAX_BODY_BYTES);
    }

    // ----------------------------------------------------------------- answers

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    private record ProblemBody(String title, List<QuoteProblem> errors) {
    }

    private QuoteResult interpret(Answer answer, QuoteRequest request) {
        int status = answer.status();

        if (status == 200) {
            return parseQuote(answer.body(), request);
        }
        if (status == 404) {
            ProblemBody problem = readProblem(answer.body());
            if (problem != null && "Restaurant not found".equals(problem.title())) {
                throw new QuoteRestaurantNotFoundException(request.restaurantId());
            }
            // a 404 from anything else means the URL is wrong, not that the restaurant is missing
            log.error("Price service answered 404 that is not 'restaurant not found': check wagba.restaurant-portal.base-url");
            throw new CatalogUnavailableException("The price service could not be used");
        }
        if (status == 422) {
            ProblemBody problem = readProblem(answer.body());
            if (problem == null || problem.errors() == null || problem.errors().isEmpty()) {
                log.error("Price service refused the quote (422) without a readable list of problems");
                throw new CatalogUnavailableException("The price service gave an unreadable answer");
            }
            throw new QuoteRejectedException(problem.errors());
        }
        if (status >= 500) {
            throw new TemporaryFailure("Price service answered " + status, null);
        }
        // 400, 401, 403 ...: repeating the same request cannot help. Usually a wrong key or a bug on our side.
        log.error("Price service answered {} to our request: check wagba.restaurant-portal.api-key", status);
        throw new CatalogUnavailableException("The price service could not be used");
    }

    private ProblemBody readProblem(byte[] body) {
        try {
            return jsonMapper.readValue(body, ProblemBody.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private QuoteResult parseQuote(byte[] body, QuoteRequest request) {
        QuoteResult result;
        try {
            result = jsonMapper.readValue(body, QuoteResult.class);
        } catch (RuntimeException e) {
            log.error("Price service sent an answer that is not a quote: {}", e.getMessage());
            throw new CatalogUnavailableException("The price service gave an unreadable answer", e);
        }
        String problem = problemWith(result, request);
        if (problem != null) {
            log.error("Price service sent a quote that cannot be trusted: {}", problem);
            throw new CatalogUnavailableException("The price service gave an answer that cannot be used");
        }
        return result;
    }

    /** Checks the quote is for this request and adds up. Returns null when it is fine. */
    private static String problemWith(QuoteResult r, QuoteRequest asked) {
        if (r == null || r.restaurantId() == null || !r.restaurantId().equals(asked.restaurantId())) {
            return "it is for another restaurant";
        }
        if (r.restaurantName() == null || r.restaurantName().isBlank()) {
            return "the restaurant name is missing";
        }
        if (r.currency() == null || !r.currency().matches("[A-Z]{3}")) {
            return "the currency is missing";
        }
        if (r.quotedAt() == null) {
            return "the quote time is missing";
        }
        if (r.items() == null || r.items().size() != asked.items().size()) {
            return "the number of lines differs from the request";
        }
        long subtotal = 0;
        try {
            for (int i = 0; i < r.items().size(); i++) {
                QuoteResult.Line got = r.items().get(i);
                QuoteRequest.Line wanted = asked.items().get(i);
                String where = "line " + (i + 1);

                List<QuoteResult.Option> options = got.options() == null ? List.of() : got.options();
                int wantedOptions = wanted.optionIds() == null ? 0 : wanted.optionIds().size();
                if (got.itemId() == null || !got.itemId().equals(wanted.itemId())
                        || got.quantity() != wanted.quantity() || options.size() != wantedOptions) {
                    return where + " does not match the request";
                }
                if (got.name() == null || got.name().isBlank() || got.unitBasePriceMinor() < 0) {
                    return where + " has no valid name or price";
                }
                long optionsTotal = 0;
                for (QuoteResult.Option o : options) {
                    if (o.optionId() == null || o.name() == null || o.groupName() == null || o.extraPriceMinor() < 0) {
                        return where + " has an invalid option";
                    }
                    optionsTotal = Math.addExact(optionsTotal, o.extraPriceMinor());
                }
                long unit = Math.addExact(got.unitBasePriceMinor(), optionsTotal);
                if (optionsTotal != got.optionsUnitTotalMinor() || unit != got.unitPriceMinor()
                        || Math.multiplyExact(unit, (long) got.quantity()) != got.lineTotalMinor()) {
                    return where + " does not add up";
                }
                subtotal = Math.addExact(subtotal, got.lineTotalMinor());
            }
        } catch (ArithmeticException e) {
            return "the amounts are out of range";
        }
        return subtotal == r.subtotalMinor() ? null : "the subtotal does not match the lines";
    }

    // ------------------------------------------------------------------ set up

    private static void validate(RestaurantPortalProperties p) {
        if (p.baseUrl() == null || p.baseUrl().isBlank()) {
            throw new IllegalStateException("wagba.restaurant-portal.base-url is required");
        }
        if (p.apiKey() == null || p.apiKey().length() < 16) {
            throw new IllegalStateException("wagba.restaurant-portal.api-key must be at least 16 characters long");
        }
        if (p.maxAttempts() < 1 || p.maxAttempts() > 10) {
            throw new IllegalStateException("wagba.restaurant-portal.max-attempts must be between 1 and 10");
        }
        if (p.connectTimeoutMs() < 1 || p.readTimeoutMs() < 1) {
            throw new IllegalStateException("wagba.restaurant-portal timeouts must be positive");
        }
        if (p.breakerFailureThreshold() < 1 || p.breakerOpenMs() < 1) {
            throw new IllegalStateException("wagba.restaurant-portal breaker settings must be positive");
        }
    }
}