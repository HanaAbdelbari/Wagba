package com.wagba.simulator.security;

import com.wagba.simulator.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The payment endpoints do not exist yet. A request that passes the security answers 404 (nothing is mapped
 * there), a request that does not pass answers 401: so 404 is the success signal in these tests.
 */
class SecurityIntegrationTest extends IntegrationTestBase {

    private static final String GATEWAY = "/gateway/v1/payment-intents";
    private static final String SIMULATOR = "/simulator/scenarios";

    @Test
    void theHealthCheck_needsNoKey() throws Exception {
        get("/actuator/health", null, null).andExpect(result ->
                assertThat(result.getResponse().getStatus()).isNotIn(401, 403, 404));
    }

    @Test
    void theGatewayWithoutAKey_isUnauthorized_asAProblemDocument() throws Exception {
        get(GATEWAY, null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("A valid merchant API key is required in the X-Api-Key header"));
    }

    @Test
    void aWrongMerchantKey_isUnauthorized() throws Exception {
        get(GATEWAY, "X-Api-Key", "not-the-key").andExpect(status().isUnauthorized());
        get(GATEWAY, "X-Api-Key", MERCHANT_KEY + "x").andExpect(status().isUnauthorized());
        get(GATEWAY, "X-Api-Key", "").andExpect(status().isUnauthorized());
    }

    @Test
    void theMerchantKey_passesTheSecurityOfTheGateway_forEveryMethod() throws Exception {
        for (HttpMethod method : new HttpMethod[]{HttpMethod.GET, HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE}) {
            call(method, GATEWAY, "X-Api-Key", MERCHANT_KEY).andExpect(status().isNotFound());
        }
    }

    @Test
    void aKeyInTheWrongHeader_isNotAKey() throws Exception {
        get(GATEWAY, "X-Developer-Key", MERCHANT_KEY).andExpect(status().isUnauthorized());
        get(SIMULATOR, "X-Api-Key", DEVELOPER_KEY).andExpect(status().isUnauthorized());
        // and not in the query or in Authorization either, so it never ends up in an access log
        get(GATEWAY + "?apiKey=" + MERCHANT_KEY, null, null).andExpect(status().isUnauthorized());
        get(GATEWAY, "Authorization", "Bearer " + MERCHANT_KEY).andExpect(status().isUnauthorized());
    }

    @Test
    void theDeveloperKey_doesNotOpenTheGateway() throws Exception {
        get(GATEWAY, "X-Api-Key", DEVELOPER_KEY).andExpect(status().isUnauthorized());
    }

    @Test
    void theMerchantKey_doesNotOpenTheTestControls() throws Exception {
        get(SIMULATOR, "X-Developer-Key", MERCHANT_KEY).andExpect(status().isUnauthorized());
        get(SIMULATOR, null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("A valid developer key is required in the X-Developer-Key header"));
    }

    @Test
    void theDeveloperKey_passesTheSecurityOfTheTestControls() throws Exception {
        get(SIMULATOR, "X-Developer-Key", DEVELOPER_KEY).andExpect(status().isNotFound());
        call(HttpMethod.PUT, "/simulator/config", "X-Developer-Key", DEVELOPER_KEY).andExpect(status().isNotFound());
    }

    @Test
    void noKeyOpensAnythingElse() throws Exception {
        for (String path : new String[]{"/", "/orders", "/admin/payments", "/v3/api-docs", "/actuator/env", "/gateway-v1"}) {
            get(path, null, null).andExpect(status().isUnauthorized());
            get(path, "X-Api-Key", MERCHANT_KEY).andExpect(status().isUnauthorized());
            get(path, "X-Developer-Key", DEVELOPER_KEY).andExpect(status().isUnauthorized());
        }
    }
}