package io.github.harshitaseeja.commutepool.app;

import io.github.harshitaseeja.commutepool.application.SearchRides;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * When {@code max-concurrent} searches are already running, the next is refused at once with a
 * 503 and {@code Retry-After}, over real HTTP. The searches already running still finish normally
 * (ADR-0007). The use case is stubbed to hold its callers until released, so the test controls
 * exactly how many run at once.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "commute-pool.search.max-concurrent=2")
@Import(PostgresContainer.class)
class SearchLoadSheddingTest {

    @LocalServerPort
    int port;

    @MockitoBean
    SearchRides searchRides;

    /**
     * HTTP/1.1, so each request gets its own connection. The default (HTTP/2 with an h2c upgrade)
     * may hold the second request until it knows how the first connection upgrades, and the first
     * is deliberately stuck in the stubbed search: the two never both start.
     */
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    @Test
    void theSearchBeyondTheLimitIsRefusedAtOnce() throws Exception {
        CountDownLatch running = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        when(searchRides.search(any())).thenAnswer(call -> {
            running.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return new SearchRides.Result(List.of(), 0, 0, Map.of());
        });

        CompletableFuture<HttpResponse<String>> first = search();
        CompletableFuture<HttpResponse<String>> second = search();
        assertThat(running.await(10, TimeUnit.SECONDS)).as("both searches started").isTrue();

        HttpResponse<String> third = search().get(5, TimeUnit.SECONDS);
        release.countDown();

        assertThat(third.statusCode()).isEqualTo(503);
        assertThat(third.headers().firstValue("Retry-After")).hasValue("1");
        assertThat(first.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(second.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
        assertThat(search().get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200); // permits came back
    }

    private CompletableFuture<HttpResponse<String>> search() {
        Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        URI uri = URI.create("http://localhost:" + port
                + "/rides?fromLat=12.951&fromLon=77.62&toLat=12.951&toLon=77.69&leaveAt=" + tomorrow);
        return http.sendAsync(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
    }
}
