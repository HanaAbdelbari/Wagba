package com.wagba.simulator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final String MERCHANT_KEY = "test-merchant-key-0123456789";
    protected static final String DEVELOPER_KEY = "test-developer-key-0123456789";

    @Autowired
    protected MockMvc mvc;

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