package com.wagba.orders.quote;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real HTTP against a tiny fake of restaurant-portal: no Spring, no database. */
class RestaurantPortalCatalogClientTest {

    private static final String KEY = "test-internal-key-0123456789";
    private static final UUID RESTAURANT = UUID.randomUUID();
    private static final UUID ITEM = UUID.randomUUID();
    private static final UUID GROUP = UUID.randomUUID();
    private static final UUID OPTION = UUID.randomUUID();

    private static final QuoteRequest REQUEST = new QuoteRequest(RESTAURANT,
            List.of(new QuoteRequest.Line(ITEM, 2, List.of(OPTION))));

    // ------------------------------------------------------------ canned answers

    record Reply(int status, String body, long delayMs) {
        static Reply json(int status, String body) {
            return new Reply(status, body, 0);
        }
    }

    /** What restaurant-portal answers for REQUEST: 2 x (150.00 + 25.00 Large). */
    private static String quoteJson(long subtotal) {
        return """
                { "restaurantId": "%s", "restaurantName": "Pizza House", "currency": "EGP",
                  "items": [ { "itemId": "%s", "name": "Margherita", "quantity": 2, "unitBasePriceMinor": 15000,
                    "options": [ { "optionId": "%s", "groupId": "%s", "groupName": "Size", "name": "Large",
                                   "extraPriceMinor": 2500 } ],
                    "optionsUnitTotalMinor": 2500, "unitPriceMinor": 17500, "lineTotalMinor": 35000,
                    "itemVersion": 4 } ],
                  "subtotalMinor": %d, "quotedAt": "2026-12-13T10:00:00Z", "somethingNew": true }
                """.formatted(RESTAURANT, ITEM, OPTION, GROUP, subtotal);
    }

    private static final Reply OK = Reply.json(200, quoteJson(35000));
    private static final Reply SERVER_ERROR = Reply.json(500, "{\"title\":\"Internal server error\"}");
    private static final Reply UNAVAILABLE = Reply.json(503, "");

    // ----------------------------------------------------------------- the fake

    static final class FakeCatalog implements AutoCloseable {
        final HttpServer server;
        final ExecutorService pool = Executors.newCachedThreadPool();
        final AtomicInteger requests = new AtomicInteger();
        final Queue<Reply> script = new ConcurrentLinkedQueue<>();
        volatile Reply fallback = OK;
        volatile String lastMethod;
        volatile String lastPath;
        volatile String lastBody;
        volatile Headers lastHeaders;

        FakeCatalog() throws IOException {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(pool);
            server.createContext("/", exchange -> {
                requests.incrementAndGet();
                lastMethod = exchange.getRequestMethod();
                lastPath = exchange.getRequestURI().getPath();
                lastHeaders = exchange.getRequestHeaders();
                lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Reply reply = Optional.ofNullable(script.poll()).orElse(fallback);
                try {
                    if (reply.delayMs() > 0) {
                        Thread.sleep(reply.delayMs());
                    }
                    byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
                    if (body.length > 0) {
                        exchange.getResponseBody().write(body);
                    }
                } catch (IOException | InterruptedException ignored) {
                    // the client may have given up already (that is the point of the timeout test)
                } finally {
                    exchange.close();
                }
            });
            server.start();
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
            pool.shutdownNow();
        }
    }

    private final List<FakeCatalog> started = new ArrayList<>();

    @AfterEach
    void stopFakes() {
        started.forEach(FakeCatalog::close);
        MDC.clear();
    }

    private FakeCatalog fake() throws IOException {
        FakeCatalog f = new FakeCatalog();
        started.add(f);
        return f;
    }

    private static RestaurantPortalCatalogClient client(FakeCatalog fake, int breakerThreshold, long readTimeoutMs,
                                                        Clock clock) {
        return new RestaurantPortalCatalogClient(
                new RestaurantPortalProperties(fake.baseUrl(), KEY, 2000, readTimeoutMs, 3,
                        new long[]{1, 1}, breakerThreshold, 30_000),
                JsonMapper.builder().build(), clock);
    }

    private static RestaurantPortalCatalogClient client(FakeCatalog fake) {
        return client(fake, 100, 3000, Clock.systemUTC());
    }

    // -------------------------------------------------------------------- tests

    @Test
    void aGoodQuote_isParsed_andTheRequestIsWellFormed() throws Exception {
        FakeCatalog fake = fake();

        QuoteResult result = client(fake).quote(REQUEST);

        assertThat(result.restaurantName()).isEqualTo("Pizza House");
        assertThat(result.currency()).isEqualTo("EGP");
        assertThat(result.subtotalMinor()).isEqualTo(35000);
        assertThat(result.quotedAt()).isEqualTo(Instant.parse("2026-12-13T10:00:00Z"));
        assertThat(result.items()).singleElement().satisfies(line -> {
            assertThat(line.name()).isEqualTo("Margherita");
            assertThat(line.unitPriceMinor()).isEqualTo(17500);
            assertThat(line.lineTotalMinor()).isEqualTo(35000);
            assertThat(line.itemVersion()).isEqualTo(4);
            assertThat(line.options()).singleElement().satisfies(o -> {
                assertThat(o.groupName()).isEqualTo("Size");
                assertThat(o.name()).isEqualTo("Large");
            });
        });

        assertThat(fake.requests.get()).isEqualTo(1);
        assertThat(fake.lastMethod).isEqualTo("POST");
        assertThat(fake.lastPath).isEqualTo("/internal/catalog/quote");
        assertThat(fake.lastHeaders.getFirst("X-Internal-Key")).isEqualTo(KEY);
        assertThat(fake.lastHeaders.getFirst("Content-Type")).contains("application/json");
        assertThat(fake.lastBody).contains(RESTAURANT.toString(), ITEM.toString(), OPTION.toString())
                .contains("\"quantity\":2");
    }

    @Test
    void theCorrelationId_isForwardedToTheCatalog() throws Exception {
        FakeCatalog fake = fake();
        String correlationId = UUID.randomUUID().toString();
        MDC.put("correlationId", correlationId);

        client(fake).quote(REQUEST);

        assertThat(fake.lastHeaders.getFirst("X-Correlation-Id")).isEqualTo(correlationId);
    }

    @Test
    void aMissingRestaurant_isRecognisedByItsAnswer_andNotRetried() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = Reply.json(404, "{\"title\":\"Restaurant not found\",\"status\":404}");

        assertThatThrownBy(() -> client(fake).quote(REQUEST)).isInstanceOf(QuoteRestaurantNotFoundException.class);
        assertThat(fake.requests.get()).isEqualTo(1);
    }

    @Test
    void aNotFoundFromAnythingElse_isAConfigurationProblem_notAMissingRestaurant() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = Reply.json(404, "<html>no such page</html>"); // for example a wrong base-url

        assertThatThrownBy(() -> client(fake).quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(1);
    }

    @Test
    void aRefusedQuote_carriesEveryProblem_andIsNotRetried() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = Reply.json(422, """
                { "title": "Quote rejected", "status": 422, "errors": [
                  { "code": "ITEM_UNAVAILABLE", "message": "'Cola' is currently unavailable",
                    "lineIndex": 0, "itemId": "%s", "groupId": null, "optionId": null },
                  { "code": "OPTION_SELECTION_TOO_FEW", "message": "Choose at least 1 option(s) for 'Size'",
                    "lineIndex": 1, "itemId": "%s", "groupId": "%s", "optionId": null } ] }
                """.formatted(ITEM, ITEM, GROUP));

        assertThatThrownBy(() -> client(fake).quote(REQUEST))
                .isInstanceOfSatisfying(QuoteRejectedException.class, ex -> {
                    assertThat(ex.getProblems()).extracting(QuoteProblem::code)
                            .containsExactly("ITEM_UNAVAILABLE", "OPTION_SELECTION_TOO_FEW");
                    assertThat(ex.getProblems()).extracting(QuoteProblem::lineIndex).containsExactly(0, 1);
                    assertThat(ex.getProblems().get(1).groupId()).isEqualTo(GROUP);
                });
        assertThat(fake.requests.get()).isEqualTo(1);
    }

    @Test
    void temporaryServerErrors_areRetried_untilTheyPass() throws Exception {
        FakeCatalog fake = fake();
        fake.script.add(UNAVAILABLE);
        fake.script.add(SERVER_ERROR);
        // the third answer is the fallback: OK

        QuoteResult result = client(fake).quote(REQUEST);

        assertThat(result.subtotalMinor()).isEqualTo(35000);
        assertThat(fake.requests.get()).isEqualTo(3);
    }

    @Test
    void aServerThatKeepsFailing_isGivenUpOnAfterTheLastAttempt() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = SERVER_ERROR;

        assertThatThrownBy(() -> client(fake).quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(3);
    }

    @Test
    void aRejectedKeyOrRequest_isNotRetried() throws Exception {
        FakeCatalog fake = fake();
        RestaurantPortalCatalogClient client = client(fake);

        fake.fallback = Reply.json(401, "{\"title\":\"Unauthorized\"}");
        assertThatThrownBy(() -> client.quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(1);

        fake.fallback = Reply.json(400, "{\"title\":\"Invalid request\"}");
        assertThatThrownBy(() -> client.quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(2);
    }

    @Test
    void aSlowServer_isCutOffByTheReadTimeout() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = new Reply(200, quoteJson(35000), 1500); // answers, but far too late

        long started = System.nanoTime();
        assertThatThrownBy(() -> client(fake, 100, 300, Clock.systemUTC()).quote(REQUEST))
                .isInstanceOf(CatalogUnavailableException.class);
        long tookMs = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertThat(fake.requests.get()).isEqualTo(3);   // it tried every time
        assertThat(tookMs).isLessThan(1400);            // and never waited for a whole slow answer
    }

    @Test
    void aServerThatIsDown_isReportedAsUnavailable() throws Exception {
        FakeCatalog fake = fake();
        RestaurantPortalCatalogClient client = client(fake);
        fake.close(); // nothing listens on that port any more

        assertThatThrownBy(() -> client.quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void anAnswerThatIsNotAQuote_isNotRetried() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = Reply.json(200, "<html>maintenance page</html>");

        assertThatThrownBy(() -> client(fake).quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(1);
    }

    @Test
    void anAnswerThatDoesNotAddUp_isRefused() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = Reply.json(200, quoteJson(34999)); // the lines say 35000

        assertThatThrownBy(() -> client(fake).quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(1);
    }

    @Test
    void aQuoteForAnotherRestaurant_isRefused() throws Exception {
        FakeCatalog fake = fake();
        QuoteRequest other = new QuoteRequest(UUID.randomUUID(), REQUEST.items());

        assertThatThrownBy(() -> client(fake).quote(other)).isInstanceOf(CatalogUnavailableException.class);
    }

    @Test
    void theBreaker_opensAfterRepeatedFailures_failsFast_andRecovers() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = SERVER_ERROR;
        MutableClock clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
        RestaurantPortalCatalogClient client = client(fake, 2, 3000, clock);

        assertThatThrownBy(() -> client.quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThatThrownBy(() -> client.quote(REQUEST)).isInstanceOf(CatalogUnavailableException.class);
        assertThat(fake.requests.get()).isEqualTo(6);  // 2 calls x 3 attempts
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);

        // now it fails at once, without touching the server
        assertThatThrownBy(() -> client.quote(REQUEST))
                .isInstanceOf(CatalogUnavailableException.class).hasMessageContaining("paused");
        assertThat(fake.requests.get()).isEqualTo(6);

        // the service recovers, and the breaker tries again after its pause
        fake.fallback = OK;
        clock.advance(Duration.ofSeconds(31));
        assertThat(client.quote(REQUEST).subtotalMinor()).isEqualTo(35000);
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(client.quote(REQUEST).subtotalMinor()).isEqualTo(35000);
    }

    @Test
    void businessAnswers_neverTripTheBreaker() throws Exception {
        FakeCatalog fake = fake();
        fake.fallback = Reply.json(422, "{\"errors\":[{\"code\":\"ITEM_UNAVAILABLE\",\"message\":\"sold out\",\"lineIndex\":0}]}");
        RestaurantPortalCatalogClient client = client(fake, 2, 3000, Clock.systemUTC());

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> client.quote(REQUEST)).isInstanceOf(QuoteRejectedException.class);
        }
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);

        fake.fallback = OK;
        assertThat(client.quote(REQUEST).subtotalMinor()).isEqualTo(35000);
    }

    @Test
    void aMisconfiguredClient_failsAtStartup() {
        RestaurantPortalProperties shortKey = new RestaurantPortalProperties("http://localhost:5002", "short",
                2000, 5000, 3, new long[]{200}, 5, 30_000);

        assertThatThrownBy(() -> new RestaurantPortalCatalogClient(shortKey, JsonMapper.builder().build(),
                Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("api-key");
    }
}