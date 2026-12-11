package io.github.harshitaseeja.commutepool.matching;

/**
 * What {@link TripMatcher} says about one trip and one rider: an {@link Offer}, or a
 * {@link Rejected} with the reason.
 *
 * <p>{@code sealed} means these are the only two kinds, so a {@code switch} over a result must
 * handle both, and the compiler checks it.
 */
public sealed interface MatchResult permits Offer, MatchResult.Rejected {

    /** The trip can't serve the rider, and why. */
    record Rejected(Rejection reason) implements MatchResult {
    }
}
