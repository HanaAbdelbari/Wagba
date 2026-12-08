package com.wagba.restaurants;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiContractIntegrationTest extends IntegrationTestBase {

    @Test
    void malformedJson_isA400_notA500() throws Exception {
        doPost("/restaurants", owner1(), "{ \"name\": \"Broken")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void validationErrors_listEveryInvalidField() throws Exception {
        doPost("/restaurants", owner1(), "{ \"name\": \"\", \"phone\": \"abc\", \"address\": \"\" }")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.phone").exists())
                .andExpect(jsonPath("$.errors.address").exists());
    }

    @Test
    void anIdThatIsNotAUuid_isA400() throws Exception {
        doGet("/restaurants/abc", null).andExpect(status().isBadRequest());
        doGet("/admin/restaurants/abc", admin()).andExpect(status().isBadRequest());
    }

    @Test
    void aMissingRestaurant_isA404_withAProblemBody() throws Exception {
        doGet("/restaurants/" + UUID.randomUUID(), null)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Restaurant not found"));
    }

    @Test
    void aWrongMethod_isA405() throws Exception {
        doDelete("/restaurants", owner1()).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void security_answersInTheSameProblemFormat() throws Exception {
        doGet("/restaurants/mine", null)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        doPost("/restaurants", customer(), "{ \"name\": \"x\", \"phone\": \"+201000000000\", \"address\": \"x\" }")
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        doGet("/admin/restaurants", owner1()).andExpect(status().isForbidden());
    }

    @Test
    void theApiDocs_areGenerated_andListEveryGroupOfEndpoints() throws Exception {
        // this is the check that catches a springdoc version that does not fit Spring Boot
        doGet("/v3/api-docs", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Wagba Restaurant Portal API"))
                .andExpect(jsonPath("$.paths['/restaurants']").exists())
                .andExpect(jsonPath("$.paths['/restaurants/{id}/menu']").exists())
                .andExpect(jsonPath("$.paths['/admin/restaurants/{id}/approve']").exists())
                .andExpect(jsonPath("$.paths['/items/{itemId}/option-groups']").exists())
                .andExpect(jsonPath("$.paths['/internal/catalog/quote']").exists())
                .andExpect(jsonPath("$.components.securitySchemes['bearer-jwt']").exists())
                .andExpect(jsonPath("$.components.securitySchemes['internal-key']").exists());
    }
}