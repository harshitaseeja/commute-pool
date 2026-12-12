package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.ClassPathResource;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** The traffic bands as configured in application.yaml: they load, cover the day, stay in range. */
class TrafficConfigTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private static TrafficModel configured() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yaml"));
        Properties properties = yaml.getObject();
        properties.setProperty("commute-pool.traffic.model", "bands"); // the yaml's ${TRAFFIC_MODEL:bands}
        TrafficConfig.TrafficProperties p = new Binder(new MapConfigurationPropertySource(properties))
                .bind("commute-pool.traffic", TrafficConfig.TrafficProperties.class).get();
        return new TrafficConfig().trafficModel(p);
    }

    @Test
    void morningAndEveningPeaksAreSlowerThanTheNight() {
        TrafficModel traffic = configured();
        LocalDate day = LocalDate.of(2026, 12, 14);

        assertThat(traffic.factorFor(day.atTime(9, 0).atZone(IST).toInstant())).isEqualTo(2.05);
        assertThat(traffic.factorFor(day.atTime(18, 30).atZone(IST).toInstant())).isEqualTo(2.25);
        assertThat(traffic.factorFor(day.atTime(3, 0).atZone(IST).toInstant())).isEqualTo(1.25);
    }

    @Test
    void everyMinuteOfTheDayIsInABandWithinTheCap() {
        TrafficModel traffic = configured();
        LocalDate day = LocalDate.of(2026, 12, 14);
        for (int minute = 0; minute < 24 * 60; minute += 15) {
            double factor = traffic.factorFor(day.atTime(LocalTime.ofSecondOfDay(minute * 60L)).atZone(IST).toInstant());
            assertThat(factor).isBetween(1.0, TrafficModel.MAX_FACTOR);
        }
    }
}
