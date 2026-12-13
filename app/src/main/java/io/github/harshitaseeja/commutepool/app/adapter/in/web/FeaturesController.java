package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Which optional features this server has switched on, so the map page shows only buttons that
 * work: the page may be hosted apart from the API (framing §11) and can't read its settings.
 */
@RestController
class FeaturesController {

    /** @param replays whether {@code POST /demo/replays} exists ({@link DemoController}) */
    record Features(boolean replays) {
    }

    private final Features features;

    FeaturesController(@Value("${commute-pool.demo.replays.enabled}") boolean replays) {
        this.features = new Features(replays);
    }

    @GetMapping("/features")
    Features features() {
        return features;
    }
}
