package io.github.harshitaseeja.commutepool.app;

import io.github.harshitaseeja.commutepool.application.SearchRides;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * A search cancelled by Postgres's statement timeout is answered "503, retry", not a 500. Found in
 * the first Tier B run, where the naive scan took ~5 s a search (experiment 002). The search is
 * stubbed to throw what Spring raises for a timed-out statement, so the test doesn't depend on
 * how fast the database happens to be.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainer.class)
class StatementTimeoutTest {

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    SearchRides searchRides;

    @Test
    void searchThatRunsTooLongGetsRetryAfter() {
        when(searchRides.search(any())).thenThrow(new QueryTimeoutException("canceling statement due to statement timeout"));
        Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS);

        assertThat(mvc.get().uri("/rides?fromLat=12.951&fromLon=77.62&toLat=12.951&toLon=77.69&leaveAt=" + tomorrow))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasHeader("Retry-After", "1");
    }
}
