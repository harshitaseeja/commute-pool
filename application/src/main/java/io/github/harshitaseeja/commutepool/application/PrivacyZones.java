package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;

import java.util.List;

/** Port: each driver's privacy zones, drawn once per place and kept (ADR-0011). */
public interface PrivacyZones {

    /** Every zone of this driver, oldest first. */
    List<PrivacyZone> of(DriverId driver);

    void add(DriverId driver, PrivacyZone zone);

    /**
     * Holds this driver's zones against other transactions until the current one ends, so two
     * trips starting at once can't both draw a zone for the same place: two overlapping random
     * zones would reveal their intersection (review of M2).
     */
    void lockDriver(DriverId driver);
}
