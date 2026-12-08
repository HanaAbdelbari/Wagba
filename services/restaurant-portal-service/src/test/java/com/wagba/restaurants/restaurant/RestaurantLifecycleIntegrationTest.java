package com.wagba.restaurants.restaurant;

import com.wagba.restaurants.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RestaurantLifecycleIntegrationTest extends IntegrationTestBase {

    @Test
    void onlyARestaurantUserCanCreateARestaurant() throws Exception {
        String body = """
                { "name": "Nope", "phone": "+201000000000", "address": "1 Test Street" }
                """;

        doPost("/restaurants", null, body).andExpect(status().isUnauthorized());
        doPost("/restaurants", customer(), body).andExpect(status().isForbidden());
        doPost("/restaurants", admin(), body).andExpect(status().isForbidden());
        doPost("/restaurants", owner1(), body).andExpect(status().isCreated());
    }

    @Test
    void aNewRestaurantStartsPending_andIsHiddenFromThePublic() throws Exception {
        String id = createRestaurant(owner1(), "Pending Place");

        doGet("/restaurants/" + id, null).andExpect(status().isNotFound());
        doGet("/restaurants?search=Pending", null).andExpect(jsonPath("$.totalElements").value(0));
        doGet("/restaurants/mine", owner1())
                .andExpect(jsonPath("$[0].status").value("Pending"))
                .andExpect(jsonPath("$[0].publiclyVisible").value(false));
        doGet("/admin/restaurants/" + id, admin())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerUserId").value(OWNER_1.toString()));
    }

    @Test
    void approving_makesItPublic_recordsTheReview_andHidesPrivateFields() throws Exception {
        String id = createRestaurant(owner1(), "Approved Place");

        doPost("/admin/restaurants/" + id + "/approve", admin(), "{ \"note\": \"Welcome aboard\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Approved"))
                .andExpect(jsonPath("$.reviewNote").value("Welcome aboard"))
                .andExpect(jsonPath("$.reviewedByUserId").value(ADMIN.toString()));

        doGet("/restaurants/" + id, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Approved"))
                .andExpect(jsonPath("$.ownerUserId").doesNotExist())
                .andExpect(jsonPath("$.reviewNote").doesNotExist());
        doGet("/restaurants?search=Approved", null).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void anotherOwnerCannotTouchIt_andGetsA404() throws Exception {
        String id = createRestaurant(owner1(), "Private Place");

        doPatch("/restaurants/" + id, owner2(), "{ \"name\": \"Hijacked\" }").andExpect(status().isNotFound());
        doPut("/restaurants/" + id + "/availability", owner2(), "{ \"acceptingOrders\": false }")
                .andExpect(status().isNotFound());
        doPut("/restaurants/" + id + "/working-hours", owner2(), "{ \"hours\": [] }")
                .andExpect(status().isNotFound());
        doPost("/restaurants/" + id + "/categories", owner2(), "{ \"name\": \"Hijack\" }")
                .andExpect(status().isNotFound());

        // an id that does not exist gets exactly the same answer
        doPatch("/restaurants/" + UUID.randomUUID(), owner1(), "{ \"name\": \"Ghost\" }")
                .andExpect(status().isNotFound());
        doGet("/restaurants/mine", owner2()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void anOwnerCannotApproveTheirOwnRestaurant() throws Exception {
        String id = createRestaurant(owner1(), "Self Approved");

        doPost("/admin/restaurants/" + id + "/approve", owner1(), null).andExpect(status().isForbidden());
        doPost("/admin/restaurants/" + id + "/approve", null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void rejecting_needsAReason_andIsFinal() throws Exception {
        String id = createRestaurant(owner1(), "Rejected Place");

        doPost("/admin/restaurants/" + id + "/reject", admin(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.reason").exists());
        doPost("/admin/restaurants/" + id + "/reject", admin(), "{ \"reason\": \"Missing license\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("Rejected"));

        // the owner sees the reason in their own list
        doGet("/restaurants/mine", owner1()).andExpect(jsonPath("$[0].reviewNote").value("Missing license"));
        // a rejected restaurant cannot be approved
        doPost("/admin/restaurants/" + id + "/approve", admin(), null).andExpect(status().isConflict());
    }

    @Test
    void aSuspendedRestaurant_isHidden_cannotBeEdited_andComesBackWhenReactivated() throws Exception {
        String id = createRestaurant(owner1(), "Suspended Place");
        approve(id);

        doPost("/admin/restaurants/" + id + "/suspend", admin(), "{ \"reason\": \"Hygiene complaint\" }")
                .andExpect(status().isOk());
        doGet("/restaurants/" + id, null).andExpect(status().isNotFound());
        doGet("/restaurants/mine", owner1()).andExpect(jsonPath("$[0].status").value("Suspended"));
        doPatch("/restaurants/" + id, owner1(), "{ \"name\": \"Renamed\" }").andExpect(status().isConflict());

        doPost("/admin/restaurants/" + id + "/reactivate", admin(), null).andExpect(status().isOk());
        doGet("/restaurants/" + id, null).andExpect(status().isOk());
        doPatch("/restaurants/" + id, owner1(), "{ \"name\": \"Renamed\" }").andExpect(status().isOk());
    }

    @Test
    void whenTheOwnerIsSuspended_theApprovedRestaurantDisappearsFromThePublic_butNotFromTheOwner() throws Exception {
        String id = createRestaurant(owner1(), "Owner Suspended Place");
        approve(id);
        doGet("/restaurants/" + id, null).andExpect(status().isOk());

        // what the users-service event consumer does
        jdbc.update("UPDATE restaurants SET owner_suspended = TRUE WHERE id = ?", UUID.fromString(id));

        doGet("/restaurants/" + id, null).andExpect(status().isNotFound());
        doGet("/restaurants?search=Suspended", null).andExpect(jsonPath("$.totalElements").value(0));
        doGet("/restaurants/" + id, owner1()).andExpect(status().isOk());
        doGet("/restaurants/" + id, admin()).andExpect(status().isOk());
    }

    @Test
    void everyRealChangeWritesOneAuditRowAndOneEvent_andANoOpWritesNothing() throws Exception {
        String id = createRestaurant(owner1(), "Audited Place");
        approve(id);
        approve(id); // already approved: harmless and silent

        assertThat(count("SELECT count(*) FROM audit_logs WHERE action = 'RESTAURANT_SUBMITTED'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM audit_logs WHERE action = 'RESTAURANT_APPROVED'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox_messages WHERE event_type = 'RestaurantSubmitted'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox_messages WHERE event_type = 'RestaurantApproved'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM outbox_messages WHERE published_at IS NOT NULL")).isZero();
    }

    @Test
    void workingHours_rejectOverlaps_andAcceptOvernightPeriods() throws Exception {
        String id = createRestaurant(owner1(), "Hours Place");

        doPut("/restaurants/" + id + "/working-hours", owner1(), """
                { "hours": [ { "dayOfWeek": 5, "opensAt": "18:00", "closesAt": "02:00" },
                             { "dayOfWeek": 6, "opensAt": "01:00", "closesAt": "05:00" } ] }
                """).andExpect(status().isBadRequest()); // Friday night runs into Saturday morning

        doPut("/restaurants/" + id + "/working-hours", owner1(), """
                { "hours": [ { "dayOfWeek": 5, "opensAt": "18:00", "closesAt": "02:00" } ] }
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].closesNextDay").value(true));
    }
}