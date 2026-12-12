package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/**
 * The public demo is rider-only (framing §10): visitors search, book and watch, while trips and
 * driving come from the simulator. So when {@code commute-pool.demo.admin-token} is set, every
 * driver-side write needs it in {@code X-Demo-Admin-Token}: publishing a trip, starting it,
 * reporting positions, arriving, boarding, no-shows. Without this, anyone could fill the database
 * with trips, or (demo driver ids come from a seed in git) drive the demo's cars (review of M4).
 */
@Component
@ConditionalOnExpression("!'${commute-pool.demo.admin-token:}'.isEmpty()")
class DriverWritesGuard extends OncePerRequestFilter {

    static final String HEADER = "X-Demo-Admin-Token";

    /** PUT /trips/{id}, POST /trips/{id}/start|positions, POST /trips/{id}/bookings/{id}/arrived|board|no-show. */
    private static final Pattern DRIVER_WRITE = Pattern.compile(
            "^(PUT /trips/[^/]+|POST /trips/[^/]+/(start|positions|bookings/[^/]+/(arrived|board|no-show)))$");

    private final byte[] token;

    DriverWritesGuard(@Value("${commute-pool.demo.admin-token}") String token) {
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String call = request.getMethod() + " " + request.getRequestURI();
        if (DRIVER_WRITE.matcher(call).matches() && !hasToken(request)) {
            response.sendError(HttpStatus.FORBIDDEN.value(), "The demo is rider-only: driving is the simulator's job.");
            return;
        }
        chain.doFilter(request, response);
    }

    /** Constant-time comparison: the time taken says nothing about how much of the token matched. */
    private boolean hasToken(HttpServletRequest request) {
        String given = request.getHeader(HEADER);
        return given != null && MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8));
    }
}
