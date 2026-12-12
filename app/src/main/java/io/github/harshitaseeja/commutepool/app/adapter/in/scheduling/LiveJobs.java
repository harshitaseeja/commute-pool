package io.github.harshitaseeja.commutepool.app.adapter.in.scheduling;

import io.github.harshitaseeja.commutepool.app.adapter.out.live.Sweepable;
import io.github.harshitaseeja.commutepool.application.RemindLateDrivers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Timers for live trips: the start reminder (framing §8.4), and forgetting positions of trips
 * that stopped reporting. Each run is short and safe to run on every server at once.
 */
@Component
class LiveJobs {

    private static final Logger log = LoggerFactory.getLogger(LiveJobs.class);

    private final RemindLateDrivers remindLateDrivers;
    private final List<Sweepable> stores;

    LiveJobs(RemindLateDrivers remindLateDrivers, List<Sweepable> stores) {
        this.remindLateDrivers = remindLateDrivers;
        this.stores = stores;
    }

    @Scheduled(fixedDelayString = "${commute-pool.live.reminder-every}", initialDelayString = "${commute-pool.live.reminder-every}")
    void remindLateDrivers() {
        int sent = remindLateDrivers.run();
        if (sent > 0) {
            log.info("Sent {} start reminders", sent);
        }
    }

    /** Redis expires keys by itself; in-memory stores need sweeping. */
    @Scheduled(fixedDelayString = "PT1M")
    void forgetStalePositions() {
        stores.forEach(Sweepable::evictExpired);
    }
}
