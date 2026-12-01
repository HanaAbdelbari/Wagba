package com.wagba.restaurants.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;

/** Deletes events that were published long ago. Events still waiting are never touched. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "wagba.outbox", name = "publisher-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxCleanup {

    private final OutboxRepository repository;
    private final Clock clock;
    private final int retentionDays;

    public OutboxCleanup(OutboxRepository repository, Clock clock,
                         @Value("${wagba.outbox.retention-days:7}") int retentionDays) {
        this.repository = repository;
        this.clock = clock;
        this.retentionDays = retentionDays;
    }

    @Scheduled(fixedDelayString = "${wagba.outbox.cleanup-interval-ms:3600000}",
            initialDelayString = "${wagba.outbox.cleanup-initial-delay-ms:60000}")
    @Transactional
    public void purgePublished() {
        int deleted = repository.deletePublishedBefore(clock.instant().minus(retentionDays, ChronoUnit.DAYS));
        if (deleted > 0) {
            log.info("Outbox cleanup: removed {} published event(s) older than {} days", deleted, retentionDays);
        }
    }
}