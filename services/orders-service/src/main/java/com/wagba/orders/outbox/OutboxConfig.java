package com.wagba.orders.outbox;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class OutboxConfig {

    /**
     * Declared on startup if missing. Same name and settings as in users-service and restaurant-portal,
     * so all services agree on it. Later configs (the consumers) must inject this bean, not declare a second one.
     */
    @Bean
    public TopicExchange eventsExchange(@Value("${wagba.events.exchange}") String name) {
        return new TopicExchange(name, true, false); // durable, not auto-delete
    }
}