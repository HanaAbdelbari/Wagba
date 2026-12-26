package com.wagba.orders.messaging;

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

    public static final String RESTAURANT_EVENTS_QUEUE = "orders-service.restaurant-events";
    public static final String RESTAURANT_EVENTS_DLQ = RESTAURANT_EVENTS_QUEUE + ".dlq";
    public static final String DEAD_LETTER_EXCHANGE = "wagba.events.dlx";
    public static final String PAYMENT_EVENTS_QUEUE = "orders-service.payment-events";
    public static final String PAYMENT_EVENTS_DLQ = PAYMENT_EVENTS_QUEUE + ".dlq";

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    /** Rejected messages (without requeue) are routed to the dead-letter exchange. */
    @Bean
    public Queue restaurantEventsQueue() {
        return QueueBuilder.durable(RESTAURANT_EVENTS_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(RESTAURANT_EVENTS_QUEUE)
                .build();
    }

    @Bean
    public Queue restaurantEventsDeadLetterQueue() {
        return QueueBuilder.durable(RESTAURANT_EVENTS_DLQ).build();
    }

    /** eventsExchange is the bean declared in OutboxConfig: there must be only one. */
    @Bean
    public Binding restaurantEventsBinding(@Qualifier("restaurantEventsQueue") Queue queue,
                                           TopicExchange eventsExchange) {
        return BindingBuilder.bind(queue).to(eventsExchange).with("restaurant.#");
    }

    @Bean
    public Binding restaurantEventsDeadLetterBinding(@Qualifier("restaurantEventsDeadLetterQueue") Queue dlq,
                                                     DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(dlq).to(deadLetterExchange).with(RESTAURANT_EVENTS_QUEUE);
    }

    @Bean
    public Queue paymentEventsQueue() {
        return QueueBuilder.durable(PAYMENT_EVENTS_QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(PAYMENT_EVENTS_QUEUE)
                .build();
    }

    @Bean
    public Queue paymentEventsDeadLetterQueue() {
        return QueueBuilder.durable(PAYMENT_EVENTS_DLQ).build();
    }

    @Bean
    public Binding paymentSucceededBinding(@Qualifier("paymentEventsQueue") Queue queue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(queue).to(eventsExchange).with("payment.succeeded");
    }

    @Bean
    public Binding paymentFailedBinding(@Qualifier("paymentEventsQueue") Queue queue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(queue).to(eventsExchange).with("payment.failed");
    }

    @Bean
    public Binding paymentEventsDeadLetterBinding(@Qualifier("paymentEventsDeadLetterQueue") Queue dlq,
                                                  DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(dlq).to(deadLetterExchange).with(PAYMENT_EVENTS_QUEUE);
    }
}