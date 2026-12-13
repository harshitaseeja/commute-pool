package io.github.harshitaseeja.commutepool.app.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets the map page call the API from another origin: the page is hosted on Cloudflare Pages,
 * the API elsewhere (framing §11). Off unless origins are listed; no credentials are ever sent
 * (no cookies: ids travel in the request).
 */
@Configuration(proxyBeanMethods = false)
public class WebConfig implements WebMvcConfigurer {

    private final String[] allowedOrigins;

    WebConfig(@Value("${commute-pool.cors.allowed-origins}") String[] allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOrigins.length == 0 || allowedOrigins[0].isBlank()) {
            return;
        }
        registry.addMapping("/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET", "PUT", "POST")
                .allowedHeaders("Content-Type", "X-Driver-Id")
                // The page waits out a 503 or 429 for as long as the server asks; cross-origin it can
                // only read that header if it's exposed.
                .exposedHeaders("Retry-After")
                .maxAge(3600);
    }
}
