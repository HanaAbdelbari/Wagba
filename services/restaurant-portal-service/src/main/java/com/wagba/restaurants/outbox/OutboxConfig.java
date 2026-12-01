package com.wagba.restaurants.outbox;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class OutboxConfig {

    /** Declared on startup if missing. Same name and settings as in users-service, so both agree on it. */
    @Bean
    public TopicExchange eventsExchange(@Value("${wagba.events.exchange}") String name) {
        return new TopicExchange(name, true, false); // durable, not auto-delete
    }
}