package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.application.LateStarts;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.app.adapter.out.persistence.TripRows.toUtc;

/**
 * {@link LateStarts} on the {@code trip} table, through the small partial index of trips that
 * haven't started or been reminded. Marking is a conditional update, so with several servers each
 * trip is reminded by exactly one.
 */
public final class JdbcLateStarts implements LateStarts {

    private final JdbcClient jdbc;

    public JdbcLateStarts(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    @Override
    public List<LateStart> dueForReminder(Instant from, Instant to, int limit) {
        return jdbc.sql("""
                        select id, driver_id, departure from trip
                        where started_at is null and start_reminded_at is null and departure between ? and ?
                        order by departure limit ?""")
                .params(toUtc(from), toUtc(to), limit)
                .query((rs, n) -> new LateStart(new TripId(rs.getObject("id", UUID.class)),
                        new DriverId(rs.getObject("driver_id", UUID.class)),
                        rs.getObject("departure", OffsetDateTime.class).toInstant()))
                .list();
    }

    @Override
    public boolean markReminded(TripId trip) {
        return jdbc.sql("update trip set start_reminded_at = now() where id = ? and start_reminded_at is null and started_at is null")
                .param(trip.value())
                .update() == 1;
    }
}
