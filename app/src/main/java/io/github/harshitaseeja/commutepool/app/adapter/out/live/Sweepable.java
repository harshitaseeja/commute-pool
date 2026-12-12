package io.github.harshitaseeja.commutepool.app.adapter.out.live;

/** An in-memory store that forgets expired entries only when told to; a timer tells it (LiveJobs). */
public interface Sweepable {

    void evictExpired();
}
