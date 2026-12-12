package io.github.harshitaseeja.commutepool.live;

import java.time.Instant;

/** How far along the route the car was, and when: what live ETAs are worked out from. */
public interface CarProgress {

    Instant at();

    int progressIndex();
}
