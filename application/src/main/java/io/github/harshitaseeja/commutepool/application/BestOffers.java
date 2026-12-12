package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.matching.Offer;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/** The best {@code capacity} offers seen so far, in {@link Offer#BEST_FIRST} order. */
final class BestOffers {

    private final int capacity;
    private final PriorityQueue<Offer> worstFirst = new PriorityQueue<>(Offer.BEST_FIRST.reversed());

    BestOffers(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1: " + capacity);
        }
        this.capacity = capacity;
    }

    void add(Offer offer) {
        worstFirst.add(offer);
        if (worstFirst.size() > capacity) {
            worstFirst.poll();
        }
    }

    /**
     * True if no offer scoring at most {@code bestScore} could make the list: it is full and its
     * worst offer scores strictly more (an equal score could still win on the tiebreaks).
     */
    boolean beatsEvery(double bestScore) {
        return worstFirst.size() == capacity && worstFirst.peek().rankScore() > bestScore;
    }

    List<Offer> bestFirst() {
        List<Offer> offers = new ArrayList<>(worstFirst);
        offers.sort(Offer.BEST_FIRST);
        return offers;
    }
}
