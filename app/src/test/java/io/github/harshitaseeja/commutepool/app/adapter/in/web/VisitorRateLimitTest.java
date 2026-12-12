package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class VisitorRateLimitTest {

    private final MovableClock clock = new MovableClock();
    private final VisitorRateLimit limit = new VisitorRateLimit(3, clock);

    private int book(String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/trips/t1/bookings/b1");
        request.addHeader("X-Forwarded-For", ip + ", 10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        limit.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void limitsEachClientAndRefillsOverTime() throws Exception {
        assertThat(book("1.2.3.4")).isEqualTo(200);
        assertThat(book("1.2.3.4")).isEqualTo(200);
        assertThat(book("1.2.3.4")).isEqualTo(200);
        assertThat(book("1.2.3.4")).isEqualTo(429);
        assertThat(book("5.6.7.8")).as("another client").isEqualTo(200);

        clock.millis += 20_000; // a third of a minute: one token back
        assertThat(book("1.2.3.4")).isEqualTo(200);
        assertThat(book("1.2.3.4")).isEqualTo(429);
    }

    @Test
    void searchesAndWatchingAreNotLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            limit.doFilter(new MockHttpServletRequest("GET", "/rides"), response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(200);
        }
    }

    private static final class MovableClock extends Clock {
        long millis = 1_000_000;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }
}
