package dev.linkforge.orchestrator.report;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.orchestrator.model.Policy;
import dev.linkforge.orchestrator.run.Event.Type;
import dev.linkforge.orchestrator.run.EventLog;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportTest {

    @Test
    void separatesWaitingFromWorkingAndMeasuresRecovery(@TempDir Path directory) {
        Path file = directory.resolve("events.jsonl");
        add(file, 0, Type.RUN_STARTED, null);
        add(file, 0, Type.STAGE_STARTED, "design");
        add(file, 10, Type.ATTEMPT_FAILED, "design");
        add(file, 12, Type.STAGE_STARTED, "design");
        add(file, 20, Type.ATTEMPT_FAILED, "design");
        add(file, 40, Type.STAGE_SUCCEEDED, "design");
        add(file, 50, Type.RUN_PAUSED, null);
        add(file, 150, Type.RUN_RESUMED, null);
        add(file, 160, Type.RUN_COMPLETED, null);

        Metrics metrics = Metrics.of(new EventLog(file, Clock.systemUTC()).all());

        assertThat(metrics.total()).isEqualTo(Duration.ofSeconds(160));
        assertThat(metrics.waiting()).isEqualTo(Duration.ofSeconds(100));
        assertThat(metrics.recoveries()).containsExactly(Duration.ofSeconds(30));
        assertThat(Metrics.table(Map.of("r", metrics)))
                .contains("| r | completed | 60.0s | 100.0s | 2 | 2 |", "Success rate 1 of 1", "MTTR 30.0s");
    }

    private static void add(Path file, int second, Type type, String stage) {
        Clock at = Clock.fixed(Instant.EPOCH.plusSeconds(second), ZoneOffset.UTC);
        new EventLog(file, at).append(type, stage, "engine", Map.of());
    }

    @Test
    void globsMatchAtAnyDepthIncludingTheTop() {
        assertThat(List.of(".env", "a/.env", "a/b/.env")).allMatch(path -> Policy.matches("**/.env", path));
        assertThat(Policy.matches("src/main/**", "src/test/A.java")).isFalse();
    }
}
