package io.github.harshitaseeja.commutepool.app;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A real Postgres in Docker for tests, started once and shared. {@code @ServiceConnection} points
 * Spring's datasource at it, so tests run the same SQL and Flyway migrations as production.
 *
 * <p>The image is built from the same {@code postgres/Dockerfile} as {@code compose.yaml}
 * (Postgres 18 + PostGIS, native on arm64; ADR-0007). Docker's layer cache makes every build after
 * the first instant.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresContainer {

    static final String IMAGE = "commute-pool-postgres:18-postgis";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        String built = new ImageFromDockerfile(IMAGE, false).withDockerfile(dockerfile()).get();
        return new PostgreSQLContainer(DockerImageName.parse(built).asCompatibleSubstituteFor("postgres"));
    }

    /** {@code postgres/Dockerfile} at the repository root, whether tests run from the module or the root. */
    private static Path dockerfile() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve("postgres").resolve("Dockerfile");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("postgres/Dockerfile not found above " + Path.of("").toAbsolutePath());
    }
}
