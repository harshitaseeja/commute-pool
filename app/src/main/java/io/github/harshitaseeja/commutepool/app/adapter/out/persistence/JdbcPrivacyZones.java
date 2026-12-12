package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.application.PrivacyZones;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Objects;

/** {@link PrivacyZones} in the {@code privacy_zone} table. */
public final class JdbcPrivacyZones implements PrivacyZones {

    private final JdbcClient jdbc;

    public JdbcPrivacyZones(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    @Override
    public List<PrivacyZone> of(DriverId driver) {
        return jdbc.sql("select centre_lat, centre_lon, radius_m from privacy_zone where driver_id = ? order by id")
                .param(driver.value())
                .query((rs, n) -> new PrivacyZone(new GeoPoint(rs.getDouble("centre_lat"), rs.getDouble("centre_lon")),
                        rs.getDouble("radius_m")))
                .list();
    }

    @Override
    public void add(DriverId driver, PrivacyZone zone) {
        jdbc.sql("insert into privacy_zone (driver_id, centre_lat, centre_lon, radius_m) values (?, ?, ?, ?)")
                .params(driver.value(), zone.centre().lat(), zone.centre().lon(), zone.radiusMeters())
                .update();
    }

    /** A transaction-scoped advisory lock on the driver's id: released at commit or rollback. */
    @Override
    public void lockDriver(DriverId driver) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(?, 0))").param(driver.value().toString())
                .query((rs, n) -> 1).single();
    }
}
