package com.wagba.simulator;

import com.wagba.simulator.merchant.MerchantProvisioner;
import com.wagba.simulator.security.SimulatorProperties;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final String MERCHANT_KEY = "test-merchant-key-0123456789";
    protected static final String DEVELOPER_KEY = "test-developer-key-0123456789";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected MerchantProvisioner provisioner;
    @Autowired
    protected SimulatorProperties props;

    /** Every test starts from empty tables and the configured merchant, exactly as after a fresh startup. */
    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE webhook_delivery_attempts, webhook_events, refunds, payment_intents, merchants CASCADE");
        provisioner.ensureConfiguredMerchant();
    }

    protected UUID merchantId() {
        return props.merchant().id();
    }

    protected long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }

    /** header = null sends no key at all. */
    protected ResultActions call(HttpMethod method, String url, String header, String key) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, url);
        if (header != null) {
            builder.header(header, key);
        }
        return mvc.perform(builder);
    }

    protected ResultActions get(String url, String header, String key) throws Exception {
        return call(HttpMethod.GET, url, header, key);
    }
}