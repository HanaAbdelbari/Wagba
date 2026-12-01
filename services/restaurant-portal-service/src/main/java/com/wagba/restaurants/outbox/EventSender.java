package com.wagba.restaurants.outbox;

import org.springframework.amqp.core.Message;

public interface EventSender {

    /** Sends one message and returns only after the broker confirmed it. Throws if it did not. */
    void send(String exchange, String routingKey, Message message);
}