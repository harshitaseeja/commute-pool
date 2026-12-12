package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The demo's rider ids are made up by the browser, so the 3-booking cap alone doesn't stop a
 * script that invents new ones (review of M4). This limits booking and replay writes per client
 * IP: a token bucket of {@code perMinute} requests, refilled continuously. Behind Caddy or
 * Render, the client is the first address in {@code X-Forwarded-For}.
 *
 * <p>In memory, per server: right for the one-server demo. Off unless a rate is set.
 */
@Component
@ConditionalOnExpression("${commute-pool.demo.writes-per-minute-per-ip:0} > 0")
class VisitorRateLimit extends OncePerRequestFilter {

    private static final int MAX_CLIENTS = 100_000;

    /** Tokens left and when they were last topped up. */
    private record Bucket(double tokens, long atMillis) {
    }

    private final double perMinute;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    VisitorRateLimit(@Value("${commute-pool.demo.writes-per-minute-per-ip}") int perMinute, Clock clock) {
        this.perMinute = perMinute;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isVisitorWrite(request) && !take(client(request))) {
            response.setHeader("Retry-After", "60");
            response.sendError(429, "Too many bookings or replays from here; wait a minute.");
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isVisitorWrite(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return ("PUT".equals(request.getMethod()) && uri.matches("/trips/[^/]+/bookings/[^/]+"))
                || ("POST".equals(request.getMethod()) && uri.equals("/demo/replays"));
    }

    private static String client(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return forwarded == null || forwarded.isBlank() ? request.getRemoteAddr() : forwarded.split(",")[0].strip();
    }

    private boolean take(String client) {
        if (buckets.size() > MAX_CLIENTS) {
            buckets.clear(); // a flood of addresses: forget them all rather than grow without bound
        }
        long now = clock.millis();
        boolean[] allowed = new boolean[1];
        buckets.compute(client, (k, b) -> {
            double tokens = b == null ? perMinute
                    : Math.min(perMinute, b.tokens() + (now - b.atMillis()) * perMinute / Duration.ofMinutes(1).toMillis());
            allowed[0] = tokens >= 1;
            return new Bucket(allowed[0] ? tokens - 1 : tokens, now);
        });
        return allowed[0];
    }
}
