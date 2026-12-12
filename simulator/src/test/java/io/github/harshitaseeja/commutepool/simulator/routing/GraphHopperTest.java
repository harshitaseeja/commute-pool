package io.github.harshitaseeja.commutepool.simulator.routing;

import io.github.harshitaseeja.commutepool.simulator.sampling.Point;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The client against responses shaped like GraphHopper 11.1's (trimmed from real ones). */
class GraphHopperTest {

    private MockRestServiceServer server;
    private GraphHopper graphHopper;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gh");
        server = MockRestServiceServer.bindTo(builder).build();
        graphHopper = new GraphHopper(builder.build());
    }

    private static final Point A = new Point(12.9121, 77.6446);
    private static final Point B = new Point(12.9352, 77.69);

    @Test
    void readsTheRouteAndItsTimes() {
        server.expect(queryParam("profile", "car")).andRespond(withSuccess("""
                {"paths":[{"distance":2100.0,"time":180000,
                  "points":{"type":"LineString","coordinates":[[77.6446,12.9121],[77.6500,12.9121],[77.6600,12.9121]]},
                  "details":{"time":[[0,1,60000],[1,2,120000]]}}]}""", MediaType.APPLICATION_JSON));

        Optional<List<TimedPoint>> route = graphHopper.route(A, B);

        assertThat(route).hasValueSatisfying(points -> assertThat(points)
                .extracting(TimedPoint::seconds).containsExactly(0.0, 60.0, 180.0));
    }

    @Test
    void pointsThatCantBeRoutedAreSkipped() {
        server.expect(queryParam("profile", "car")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("""
                        {"message":"Point 0 is out of bounds: 12.0,70.0",
                         "hints":[{"message":"Point 0 is out of bounds","details":"com.graphhopper.util.exceptions.PointOutOfBoundsException"}]}"""));

        assertThat(graphHopper.route(A, B)).isEmpty();
    }

    @Test
    void aRouteOfNoLengthIsSkipped() {
        // Seen for real: both sampled points snapped to the same road position.
        server.expect(queryParam("profile", "car")).andRespond(withSuccess("""
                {"paths":[{"distance":0.0,"time":0,
                  "points":{"type":"LineString","coordinates":[[77.6446,12.9121],[77.6446,12.9121]]},
                  "details":{"time":[]}}]}""", MediaType.APPLICATION_JSON));

        assertThat(graphHopper.route(A, B)).isEmpty();
    }

    @Test
    void anyOtherClientErrorFailsLoudly() {
        server.expect(queryParam("profile", "car")).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("""
                        {"message":"The requested profile 'car' does not exist.",
                         "hints":[{"message":"...","details":"java.lang.IllegalArgumentException"}]}"""));

        assertThatThrownBy(() -> graphHopper.route(A, B)).isInstanceOf(HttpClientErrorException.class);
    }
}
