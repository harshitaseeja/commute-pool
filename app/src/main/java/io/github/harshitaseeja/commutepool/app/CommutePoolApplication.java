package io.github.harshitaseeja.commutepool.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Starts the HTTP API: Spring Boot wiring around the application's use cases (ADR-0004). */
@SpringBootApplication
public class CommutePoolApplication {

    public static void main(String[] args) {
        SpringApplication.run(CommutePoolApplication.class, args);
    }
}
