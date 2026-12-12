package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;
import io.github.harshitaseeja.commutepool.trip.Vertex;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** The eastbound test road (77.60 → 77.70 along latitude 12.95, 10 m/s) and a fixed clock. */
final class Fixtures {

    static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final Instant DEPARTURE = Instant.parse("2026-12-14T03:00:00Z"); // 08:30 IST
    static final List<Vertex> EASTBOUND = List.of(new Vertex(new GeoPoint(12.95, 77.60), 0),
            new Vertex(new GeoPoint(12.95, 77.70), 1_083.7));

    static final DriverId DRIVER = new DriverId(UUID.fromString("00000000-0000-0000-0000-00000000d0d0"));
    static final TripPin PIN = new TripPin("1234");

    private Fixtures() {
    }

    static TripId tripId() {
        return new TripId(UUID.randomUUID());
    }
}
