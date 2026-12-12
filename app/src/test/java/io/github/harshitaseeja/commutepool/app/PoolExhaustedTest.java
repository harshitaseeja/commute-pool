package io.github.harshitaseeja.commutepool.app;

import io.github.harshitaseeja.commutepool.application.Transactions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * When every database connection is busy, a request waits briefly and then gets "503, retry",
 * not a 30-second hang followed by a 500. Here the pool has one connection and a transaction holds it.
 */
@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.datasource.hikari.connection-timeout=250"})
@AutoConfigureMockMvc
@Import(PostgresContainer.class)
class PoolExhaustedTest {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    Transactions transactions;

    @Test
    void searchAndBookingGetRetryAfterWhenNoConnectionIsFree() throws Exception {
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> transactions.inTransaction(() -> {
            holding.countDown();
            await(release);
            return null;
        }));
        assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();

        Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS);
        MvcTestResult search = mvc.get().uri("/rides?fromLat=12.951&fromLon=77.62&toLat=12.951&toLon=77.69&leaveAt="
                + tomorrow).exchange();
        MvcTestResult booking = mvc.put().uri("/trips/{t}/bookings/{b}", UUID.randomUUID(), UUID.randomUUID())
                .contentType("application/json")
                .content("{\"riderId\": \"%s\", \"pickupIndex\": 1000000, \"dropIndex\": 1000005, \"seats\": 1}".formatted(UUID.randomUUID()))
                .exchange();

        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
        assertThat(search).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasHeader("Retry-After", "1");
        assertThat(booking).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasHeader("Retry-After", "1");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
