package dev.linkforge.shortener.analytics;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class StatsController {

    private final ClickRepository clicks;

    StatsController(ClickRepository clicks) {
        this.clicks = clicks;
    }

    @GetMapping("/api/v1/links/{code}/stats")
    ResponseEntity<?> stats(@PathVariable String code) {
        if (!clicks.linkExists(code)) {
            return ResponseEntity.of(
                    ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "no link has this code")).build();
        }
        return ResponseEntity.ok(clicks.statsFor(code));
    }
}
