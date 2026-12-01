package com.wagba.restaurants.outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RabbitEventSender implements EventSender {

    private static final long CONFIRM_TIMEOUT_MS = 5_000;

    private final RabbitTemplate rabbitTemplate;

    @Override
    public void send(String exchange, String routingKey, Message message) {
        rabbitTemplate.invoke(t -> {
            t.send(exchange, routingKey, message);
            t.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS); // throws if the broker does not confirm
            return true;
        });
    }
}