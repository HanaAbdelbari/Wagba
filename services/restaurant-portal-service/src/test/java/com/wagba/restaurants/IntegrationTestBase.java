package com.wagba.restaurants;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final UUID OWNER_1 = UUID.randomUUID();
    protected static final UUID OWNER_2 = UUID.randomUUID();
    protected static final UUID CUSTOMER = UUID.randomUUID();
    protected static final UUID ADMIN = UUID.randomUUID();

    protected static final String INTERNAL_KEY = "test-internal-key-0123456789";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbc;

    /** The service only needs a public key file to start. An absolute path works from any working directory. */
    @DynamicPropertySource
    static void jwtPublicKey(DynamicPropertyRegistry registry) throws IOException {
        String path = new ClassPathResource("test-public.pem").getFile().getAbsolutePath();
        registry.add("wagba.jwt.public-key-path", () -> path);
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE processed_messages, owner_statuses, outbox_messages, audit_logs, options, "
                + "option_groups, menu_items, categories, restaurant_working_hours, restaurants CASCADE");
    }

    // ------------------------------------------------------------------ users

    /** A logged-in user as the service sees it after the token was verified. */
    protected static RequestPostProcessor asUser(UUID id, String role) {
        return jwt().jwt(j -> j.subject(id.toString()).claim("role", role))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    protected static RequestPostProcessor owner1() {
        return asUser(OWNER_1, "RestaurantUser");
    }

    protected static RequestPostProcessor owner2() {
        return asUser(OWNER_2, "RestaurantUser");
    }

    protected static RequestPostProcessor customer() {
        return asUser(CUSTOMER, "Customer");
    }

    protected static RequestPostProcessor admin() {
        return asUser(ADMIN, "SuperAdmin");
    }

    // ------------------------------------------------------------------- HTTP
    // user = null sends the request anonymously; body = null sends no body

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor user, String body)
            throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (user != null) {
            request.with(user);
        }
        return mvc.perform(request);
    }

    protected ResultActions doGet(String url, RequestPostProcessor user) throws Exception {
        return send(get(url), user, null);
    }

    protected ResultActions doPost(String url, RequestPostProcessor user, String body) throws Exception {
        return send(post(url), user, body);
    }

    protected ResultActions doPatch(String url, RequestPostProcessor user, String body) throws Exception {
        return send(patch(url), user, body);
    }

    protected ResultActions doPut(String url, RequestPostProcessor user, String body) throws Exception {
        return send(put(url), user, body);
    }

    protected ResultActions doDelete(String url, RequestPostProcessor user) throws Exception {
        return send(delete(url), user, null);
    }

    // -------------------------------------------------------------- scenarios

    /** Reads one value from a successful response. */
    protected String read(ResultActions result, String jsonPath) throws Exception {
        result.andExpect(status().is2xxSuccessful());
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath);
    }

    protected String createRestaurant(RequestPostProcessor owner, String name) throws Exception {
        return read(doPost("/restaurants", owner, """
                { "name": "%s", "phone": "+201000000000", "address": "1 Test Street" }
                """.formatted(name)), "$.id");
    }

    protected void approve(String restaurantId) throws Exception {
        doPost("/admin/restaurants/" + restaurantId + "/approve", admin(), null).andExpect(status().isOk());
    }

    /** 00:00 to 00:00 on every day means open 24 hours, so tests do not depend on the time of day. */
    protected void openAllDay(String restaurantId, RequestPostProcessor owner) throws Exception {
        StringBuilder days = new StringBuilder();
        for (int d = 1; d <= 7; d++) {
            days.append(d > 1 ? "," : "")
                    .append("{ \"dayOfWeek\": %d, \"opensAt\": \"00:00\", \"closesAt\": \"00:00\" }".formatted(d));
        }
        doPut("/restaurants/" + restaurantId + "/working-hours", owner, "{ \"hours\": [" + days + "] }")
                .andExpect(status().isOk());
    }

    protected long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }
}