package com.wagba.restaurants.menu;

import com.wagba.restaurants.IntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Arrays;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MenuAndQuoteIntegrationTest extends IntegrationTestBase {

    String restaurantId;
    String categoryId;
    String margheritaId;
    String colaId;
    String smallId;
    String largeId;
    String cheeseId;

    /** An approved restaurant, open all day: Margherita 150.00 with a required Size and optional Toppings, and Cola 30.00. */
    @BeforeEach
    void buildMenu() throws Exception {
        restaurantId = createRestaurant(owner1(), "Pizza House");
        openAllDay(restaurantId, owner1());

        categoryId = read(doPost("/restaurants/" + restaurantId + "/categories", owner1(),
                "{ \"name\": \"Pizza\" }"), "$.id");
        margheritaId = read(doPost("/restaurants/" + restaurantId + "/items", owner1(), """
                { "categoryId": "%s", "name": "Margherita", "priceMinor": 15000 }
                """.formatted(categoryId)), "$.id");
        colaId = read(doPost("/restaurants/" + restaurantId + "/items", owner1(), """
                { "categoryId": "%s", "name": "Cola", "priceMinor": 3000 }
                """.formatted(categoryId)), "$.id");

        ResultActions size = doPost("/items/" + margheritaId + "/option-groups", owner1(), """
                { "name": "Size", "minSelections": 1, "maxSelections": 1, "sortOrder": 1,
                  "options": [ { "name": "Small", "extraPriceMinor": 0, "sortOrder": 1 },
                               { "name": "Large", "extraPriceMinor": 2500, "sortOrder": 2 } ] }
                """);
        smallId = read(size, "$.options[0].id");
        largeId = read(size, "$.options[1].id");

        cheeseId = read(doPost("/items/" + margheritaId + "/option-groups", owner1(), """
                { "name": "Toppings", "minSelections": 0, "maxSelections": 3, "sortOrder": 2,
                  "options": [ { "name": "Cheese", "extraPriceMinor": 1500 } ] }
                """), "$.options[0].id");

        approve(restaurantId);
    }

    // ------------------------------------------------------------------ helpers

    private static String line(String itemId, int quantity, String... optionIds) {
        String ids = Arrays.stream(optionIds).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return "{ \"itemId\": \"%s\", \"quantity\": %d, \"optionIds\": [%s] }".formatted(itemId, quantity, ids);
    }

    private String body(String... lines) {
        return "{ \"restaurantId\": \"%s\", \"items\": [%s] }".formatted(restaurantId, String.join(",", lines));
    }

    private ResultActions quote(String body) throws Exception {
        return mvc.perform(post("/internal/catalog/quote")
                .header("X-Internal-Key", INTERNAL_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // --------------------------------------------------------------- public menu

    @Test
    void thePublicMenu_showsCategoriesItemsAndOptions() throws Exception {
        // items are ordered by sortOrder then name: Cola comes before Margherita
        doGet("/restaurants/" + restaurantId + "/menu", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("EGP"))
                .andExpect(jsonPath("$.openNow").value(true))
                .andExpect(jsonPath("$.categories[0].name").value("Pizza"))
                .andExpect(jsonPath("$.categories[0].items", hasSize(2)))
                .andExpect(jsonPath("$.categories[0].items[1].name").value("Margherita"))
                .andExpect(jsonPath("$.categories[0].items[1].optionGroups[0].name").value("Size"))
                .andExpect(jsonPath("$.categories[0].items[1].optionGroups[0].required").value(true))
                .andExpect(jsonPath("$.categories[0].items[1].optionGroups[0].options", hasSize(2)));
    }

    @Test
    void anArchivedItem_disappearsFromTheMenu() throws Exception {
        doDelete("/items/" + colaId, owner1()).andExpect(status().isNoContent());

        doGet("/restaurants/" + restaurantId + "/menu", null)
                .andExpect(jsonPath("$.categories[0].items", hasSize(1)));
        doGet("/items/" + colaId, null).andExpect(status().isNotFound());
    }

    // -------------------------------------------------------------------- quote

    @Test
    void aQuote_isPricedFromTheDatabase_inMenuOrder() throws Exception {
        // the request lists Cheese before Large, the quote follows menu order: Size, then Toppings
        quote(body(line(margheritaId, 2, cheeseId, largeId), line(colaId, 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("EGP"))
                .andExpect(jsonPath("$.restaurantName").value("Pizza House"))
                .andExpect(jsonPath("$.items[0].name").value("Margherita"))
                .andExpect(jsonPath("$.items[0].unitBasePriceMinor").value(15000))
                .andExpect(jsonPath("$.items[0].optionsUnitTotalMinor").value(4000))
                .andExpect(jsonPath("$.items[0].unitPriceMinor").value(19000))
                .andExpect(jsonPath("$.items[0].lineTotalMinor").value(38000))
                .andExpect(jsonPath("$.items[0].options[0].name").value("Large"))
                .andExpect(jsonPath("$.items[0].options[0].groupName").value("Size"))
                .andExpect(jsonPath("$.items[0].options[1].name").value("Cheese"))
                .andExpect(jsonPath("$.items[1].lineTotalMinor").value(3000))
                .andExpect(jsonPath("$.subtotalMinor").value(41000));
    }

    @Test
    void aQuote_followsPriceChangesMadeByTheOwner() throws Exception {
        doPatch("/items/" + margheritaId, owner1(), "{ \"priceMinor\": 16000 }").andExpect(status().isOk());

        quote(body(line(margheritaId, 2, largeId, cheeseId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unitBasePriceMinor").value(16000))
                .andExpect(jsonPath("$.items[0].lineTotalMinor").value(40000));
    }

    @Test
    void pricesAndNamesSentByTheClient_areIgnored() throws Exception {
        quote(body("{ \"itemId\": \"%s\", \"quantity\": 1, \"priceMinor\": 1, \"name\": \"Free cola\" }"
                .formatted(colaId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("Cola"))
                .andExpect(jsonPath("$.items[0].unitPriceMinor").value(3000));
    }

    @Test
    void aQuote_reportsEveryProblemOfEveryLineTogether() throws Exception {
        doPut("/items/" + colaId + "/availability", owner1(), "{ \"available\": false }").andExpect(status().isOk());

        quote(body(line(colaId, 1), line(margheritaId, 1))) // cola sold out, no size chosen
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors", hasSize(2)))
                .andExpect(jsonPath("$.errors[*].code", containsInAnyOrder("ITEM_UNAVAILABLE", "OPTION_SELECTION_TOO_FEW")))
                .andExpect(jsonPath("$.errors[0].lineIndex").value(0));
    }

    @Test
    void aQuote_isRefused_whenTheRestaurantStopsAcceptingOrders() throws Exception {
        doPut("/restaurants/" + restaurantId + "/availability", owner1(), "{ \"acceptingOrders\": false }")
                .andExpect(status().isOk());

        quote(body(line(colaId, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("RESTAURANT_NOT_ACCEPTING_ORDERS"));
    }

    @Test
    void anArchivedOption_cannotBeQuoted() throws Exception {
        doDelete("/options/" + cheeseId, owner1()).andExpect(status().isNoContent());

        quote(body(line(margheritaId, 1, largeId, cheeseId)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("OPTION_NOT_FOUND"));
    }

    @Test
    void anItemOfAnotherRestaurant_isNotFound() throws Exception {
        String otherId = createRestaurant(owner2(), "Sushi Corner");
        String otherCategory = read(doPost("/restaurants/" + otherId + "/categories", owner2(),
                "{ \"name\": \"Sushi\" }"), "$.id");
        String otherItem = read(doPost("/restaurants/" + otherId + "/items", owner2(), """
                { "categoryId": "%s", "name": "Salmon roll", "priceMinor": 9000 }
                """.formatted(otherCategory)), "$.id");

        quote(body(line(otherItem, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("ITEM_NOT_FOUND"));
    }

    @Test
    void invalidQuoteRequests_areBadRequests() throws Exception {
        quote(body(line(colaId, 0))).andExpect(status().isBadRequest());
        quote(body(line(colaId, 100))).andExpect(status().isBadRequest());
        quote(body(line(margheritaId, 1, smallId, smallId))).andExpect(status().isBadRequest()); // same option twice
        quote("{ \"restaurantId\": \"%s\", \"items\": [] }".formatted(restaurantId)).andExpect(status().isBadRequest());
        quote("{ \"items\": [] ").andExpect(status().isBadRequest());
    }

    @Test
    void theQuoteEndpoint_needsTheInternalKey_andNothingElseOpensIt() throws Exception {
        String json = body(line(colaId, 1));

        mvc.perform(post("/internal/catalog/quote").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/catalog/quote").header("X-Internal-Key", "wrong-key")
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isUnauthorized());
        // a bearer token is not a substitute for the key
        mvc.perform(post("/internal/catalog/quote").header("Authorization", "Bearer something")
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isUnauthorized());
        // and the key opens nothing outside /internal
        mvc.perform(get("/restaurants/mine").header("X-Internal-Key", INTERNAL_KEY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aQuote_writesNothing() throws Exception {
        long audit = count("SELECT count(*) FROM audit_logs");
        long events = count("SELECT count(*) FROM outbox_messages");

        quote(body(line(margheritaId, 2, largeId))).andExpect(status().isOk());
        quote(body(line(margheritaId, 1))).andExpect(status().isUnprocessableContent()); // a refusal writes nothing either

        assertThat(count("SELECT count(*) FROM audit_logs")).isEqualTo(audit);
        assertThat(count("SELECT count(*) FROM outbox_messages")).isEqualTo(events);
    }
}