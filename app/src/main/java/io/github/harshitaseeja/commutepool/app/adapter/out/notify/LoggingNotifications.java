package io.github.harshitaseeja.commutepool.app.adapter.out.notify;

import io.github.harshitaseeja.commutepool.application.Notifications;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;

/**
 * {@link Notifications} as log lines. Real push (Web Push with VAPID keys, or FCM) is a drop-in
 * adapter later; v1 has no app to push to (decisions log).
 */
public final class LoggingNotifications implements Notifications {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotifications.class);

    @Override
    public void remindToStart(DriverId driver, TripId trip, Instant departure) {
        log.info("Start reminder: driver {} hasn't started trip {}, due at {}", driver.value(), trip.value(), departure);
    }
}
