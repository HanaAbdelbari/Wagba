package com.wagba.restaurants.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@ConditionalOnProperty(prefix = "wagba.outbox", name = "publisher-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisher {

    private final OutboxRepository repository;
    private final EventSender sender;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final String exchange;
    private final int batchSize;

    public OutboxPublisher(OutboxRepository repository, EventSender sender, JsonMapper jsonMapper, Clock clock,
                           @Value("${wagba.events.exchange}") String exchange,
                           @Value("${wagba.outbox.batch-size:50}") int batchSize) {
        this.repository = repository;
        this.sender = sender;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.exchange = exchange;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${wagba.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxMessage> batch = repository.lockBatch(clock.instant(), batchSize);

        for (OutboxMessage m : batch) {
            try {
                send(m);
                m.setPublishedAt(clock.instant());
            } catch (Exception e) {
                int attempts = m.getAttemptCount() + 1;
                m.setAttemptCount(attempts);
                long delaySeconds = Math.min(300L, 1L << Math.min(attempts, 8)); // 2s, 4s, 8s ... 256s
                m.setNextAttemptAt(clock.instant().plusSeconds(delaySeconds));
                log.warn("Outbox: failed to publish {} ({}), attempt {}, retry in {}s: {}",
                        m.getEventType(), m.getId(), attempts, delaySeconds, e.toString());
                break; // the broker is probably down: stop this round and try again later
            }
        }
    }

    private void send(OutboxMessage m) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", m.getId().toString());
        envelope.put("eventType", m.getEventType());
        envelope.put("version", m.getEventVersion());
        envelope.put("occurredAt", m.getOccurredAt().toString());
        envelope.put("correlationId", m.getCorrelationId() == null ? null : m.getCorrelationId().toString());
        envelope.put("aggregateType", m.getAggregateType());
        envelope.put("aggregateId", m.getAggregateId().toString());
        envelope.put("aggregateVersion", m.getAggregateVersion());
        envelope.put("payload", m.getPayload());

        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setMessageId(m.getId().toString());
        props.setType(m.getEventType());
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        Message message = new Message(jsonMapper.writeValueAsBytes(envelope), props);

        sender.send(exchange, routingKey(m.getEventType()), message);
    }

    /** RestaurantSubmitted becomes restaurant.submitted, ItemPriceChanged becomes item.price.changed. */
    static String routingKey(String eventType) {
        return eventType.replaceAll("([a-z0-9])([A-Z])", "$1.$2").toLowerCase();
    }
}