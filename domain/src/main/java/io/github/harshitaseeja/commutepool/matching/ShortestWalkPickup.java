package io.github.harshitaseeja.commutepool.matching;

import java.util.Comparator;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.PriorityQueue;

/**
 * v1 rule: working pickups in order of walking distance, shortest first.
 *
 * <p>Lazy, using a lower bound. Candidates arrive nearest first by straight line, and a walk is
 * never shorter than the straight line. So the shortest walk found so far can be handed out as
 * soon as the next unseen candidate is further away in a straight line than that walk: nothing
 * unseen can beat it. On a typical route the first pickup costs a handful of walking calls
 * instead of one per point within the radius.
 */
public final class ShortestWalkPickup implements PickupStrategy {

    private static final Comparator<Pickup> SHORTEST_WALK = Comparator
            .comparingDouble((Pickup p) -> p.walk().meters())
            .thenComparingInt(p -> p.point().index());

    @Override
    public Iterator<Pickup> inPreferenceOrder(PickupSearch search) {
        return new BestFirst(search);
    }

    private static final class BestFirst implements Iterator<Pickup> {
        private final PickupSearch search;
        private final Iterator<PickupCandidate> unseen;
        private final PriorityQueue<Pickup> found = new PriorityQueue<>(SHORTEST_WALK);
        private PickupCandidate next;

        BestFirst(PickupSearch search) {
            this.search = search;
            this.unseen = search.nearestFirst().iterator();
            this.next = unseen.hasNext() ? unseen.next() : null;
        }

        @Override
        public boolean hasNext() {
            evaluateUntilBestIsCertain();
            return !found.isEmpty();
        }

        @Override
        public Pickup next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            return found.poll();
        }

        /** Walks to unseen candidates while one of them could still beat the best found so far. */
        private void evaluateUntilBestIsCertain() {
            while (next != null && (found.isEmpty() || next.straightLineMeters() < found.peek().walk().meters())) {
                search.tryPickupAt(next.point()).ifPresent(found::add);
                next = unseen.hasNext() ? unseen.next() : null;
            }
        }
    }
}
