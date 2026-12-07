package com.wagba.restaurants.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MessagingConfig {

    public static final String USER_EVENTS_QUEUE = "restaurant-portal.user-events";
    public static final String USER_EVENTS_DLQ = USER_EVENTS_QUEUE + ".dlq";
    public static final String DEAD_LETTER_EXCHANGE = "wagba.events.dlx";

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    /** Rejected messages (without requeue) are routed to the dead-letter exchange. */
    @Bean
    public Queue userEventsQueue() {
        return QueueBuilder.durable(USER_EVENTS_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(USER_EVENTS_QUEUE)
                .build();
    }

    @Bean
    public Queue userEventsDeadLetterQueue() {
        return QueueBuilder.durable(USER_EVENTS_DLQ).build();
    }

    @Bean
    public Binding userEventsBinding(@Qualifier("userEventsQueue") Queue queue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(queue).to(eventsExchange).with("user.status.changed");
    }

    @Bean
    public Binding userEventsDeadLetterBinding(@Qualifier("userEventsDeadLetterQueue") Queue dlq,
                                               DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(dlq).to(deadLetterExchange).with(USER_EVENTS_QUEUE);
    }
}