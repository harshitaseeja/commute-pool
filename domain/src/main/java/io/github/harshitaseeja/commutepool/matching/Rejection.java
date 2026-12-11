package io.github.harshitaseeja.commutepool.matching;

/**
 * Why a trip can't serve a rider. Counting them answers "why no rides?" and feeds the match-rate
 * metric (framing §14). When several apply, the matcher reports the one for the most promising
 * pickup (see {@link TripMatcher}).
 */
public enum Rejection {

    /** Start and destination are the same place. */
    SAME_START_AND_DESTINATION,

    /** No stoppable point of the route is within the pickup radius, even by straight line. */
    ROUTE_NOT_NEARBY,

    /** The route passes nearby, but the car is full at every nearby point. */
    NO_FREE_SEAT_NEARBY,

    /** There is nowhere to get out after the pickup, before the car fills up or the route ends. */
    NO_DROP_AFTER_PICKUP,

    /** The car would take the rider further from the destination, not closer. */
    NOT_TOWARDS_DESTINATION,

    /** The car doesn't get the rider as close as their minimum match. */
    BELOW_MIN_MATCH,

    /** Most of the rider's progress would be their own walk, not the ride. */
    CAR_SHARE_TOO_SMALL,

    /** Promising points exist, but none is within walking distance with the driver due in the window. */
    NO_PICKUP_ON_TIME
}
