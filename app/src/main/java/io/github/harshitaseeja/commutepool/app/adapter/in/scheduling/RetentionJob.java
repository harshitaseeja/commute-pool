package io.github.harshitaseeja.commutepool.app.adapter.in.scheduling;

import io.github.harshitaseeja.commutepool.application.PurgeOldTrips;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes old trips every {@code commute-pool.retention.every}, when retention is switched on. */
@Component
@ConditionalOnProperty(name = "commute-pool.retention.enabled", havingValue = "true")
class RetentionJob {

    private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

    private final PurgeOldTrips purge;

    RetentionJob(PurgeOldTrips purge) {
        this.purge = purge;
    }

    @Scheduled(fixedDelayString = "${commute-pool.retention.every}", initialDelayString = "PT1M")
    void purge() {
        int deleted = purge.run();
        if (deleted > 0) {
            log.info("Retention: deleted {} old trips", deleted);
        }
    }
}
