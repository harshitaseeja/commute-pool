package io.github.harshitaseeja.commutepool.simulator.sampling;

import io.github.harshitaseeja.commutepool.simulator.scenario.Place;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Turns a scenario into driver trips and rider searches. Trips and searches use separate random
 * streams, so changing the number of riders doesn't change a single trip.
 */
public final class Planner {

    private Planner() {
    }

    /** Every driver's morning trip, and for {@code eveningShare} of them the trip home. */
    public static List<PlannedTrip> trips(Scenario s) {
        Sampler sampler = new Sampler(s.seed());
        List<PlannedTrip> trips = new ArrayList<>();
        for (int i = 0; i < s.drivers(); i++) {
            Place home = sampler.place(s.homes());
            Place hub = sampler.place(s.hubs());
            Point homePoint = sampler.pointNear(home);
            Point hubPoint = sampler.pointNear(hub);
            int seats = sampler.seats(s.seatWeights());
            LocalTime morning = sampler.time(s.morning());
            UUID driver = driverId(s, i);
            trips.add(new PlannedTrip(id(s, "trip", i, Direction.MORNING), home.name(), hub.name(), Direction.MORNING,
                    morning, seats, homePoint, hubPoint, driver));
            if (sampler.chance(s.eveningShare())) {
                trips.add(new PlannedTrip(id(s, "trip", i, Direction.EVENING), home.name(), hub.name(), Direction.EVENING,
                        sampler.time(s.evening()), seats, hubPoint, homePoint, driver));
            }
        }
        return trips;
    }

    /** Morning rider searches, from the same places and time band as the drivers. */
    public static List<RiderSearch> riderSearches(Scenario s) {
        Sampler sampler = new Sampler(~s.seed());
        List<RiderSearch> searches = new ArrayList<>();
        for (int i = 0; i < s.riders(); i++) {
            Place home = sampler.place(s.homes());
            Place hub = sampler.place(s.hubs());
            searches.add(new RiderSearch(home.name(), hub.name(), sampler.pointNear(home), sampler.pointNear(hub),
                    sampler.time(s.morning())));
        }
        return searches;
    }

    /** Driver {@code index} of the scenario: the same person every simulated day. */
    static UUID driverId(Scenario s, int index) {
        String key = s.name() + ":" + s.seed() + ":driver:" + index;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    /** The same scenario, seed and position always give the same id, so publishing twice is a retry. */
    private static UUID id(Scenario s, String kind, int index, Direction direction) {
        String key = s.name() + ":" + s.seed() + ":" + kind + ":" + index + ":" + direction;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }
}
