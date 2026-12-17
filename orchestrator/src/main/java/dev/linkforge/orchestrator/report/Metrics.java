package dev.linkforge.orchestrator.report;

import dev.linkforge.orchestrator.run.Event;
import dev.linkforge.orchestrator.run.Event.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reliability figures for one run, computed from its events.
 *
 * @param waiting time spent paused for a person
 * @param recoveries how long each failure took, from the first failed attempt of a stage until
 *     that stage succeeded
 */
public record Metrics(
        String outcome, Duration total, Duration waiting, int stageRuns, int failedAttempts, int fallbacks,
        int repairs, int rollbacks, int reopened, int approvals, int rejections, long tokens,
        List<Duration> recoveries) {

    public static Metrics of(List<Event> events) {
        Map<Type, Integer> count = new HashMap<>();
        events.forEach(event -> count.merge(event.type(), 1, Integer::sum));
        Duration waiting = Duration.ZERO;
        Instant idleSince = null;
        long tokens = 0;
        Map<String, Instant> failing = new HashMap<>();
        Set<String> started = new HashSet<>();
        List<Duration> recoveries = new ArrayList<>();
        for (Event event : events) {
            switch (event.type()) {
                case RUN_PAUSED, RUN_STOPPED -> idleSince = event.time();
                case RUN_RESUMED -> {
                    if (idleSince != null) {
                        waiting = waiting.plus(Duration.between(idleSince, event.time()));
                        idleSince = null;
                    }
                }
                case STAGE_STARTED -> started.add(event.stage());
                case ATTEMPT_FAILED, REPAIR_REQUESTED -> failing.putIfAbsent(event.stage(), event.time());
                case STAGE_SUCCEEDED, APPROVAL_REQUESTED, CLARIFICATION_REQUESTED -> {
                    Instant since = failing.remove(event.stage());
                    if (since != null) {
                        recoveries.add(Duration.between(since, event.time()));
                    }
                }
                default -> { }
            }
            if (event.data().get("tokens") instanceof Number used) {
                tokens += used.longValue();
            }
        }
        Event last = events.getLast();
        String outcome = switch (last.type()) {
            case RUN_COMPLETED -> "completed";
            case RUN_FAILED -> "failed";
            case RUN_STOPPED -> "stopped";
            case RUN_PAUSED -> "waiting";
            default -> "running";
        };
        return new Metrics(outcome, Duration.between(events.getFirst().time(), last.time()), waiting,
                count.getOrDefault(Type.STAGE_STARTED, 0), count.getOrDefault(Type.ATTEMPT_FAILED, 0),
                count.getOrDefault(Type.FALLBACK_ENGAGED, 0), count.getOrDefault(Type.REPAIR_REQUESTED, 0),
                count.getOrDefault(Type.CHANGES_ROLLED_BACK, 0), count.getOrDefault(Type.STAGE_INVALIDATED, 0),
                count.getOrDefault(Type.APPROVAL_GRANTED, 0), count.getOrDefault(Type.APPROVAL_REJECTED, 0),
                tokens, recoveries);
    }

    /** A table over several runs, with totals that only make sense across runs. */
    public static String table(Map<String, Metrics> runs) {
        StringBuilder text = new StringBuilder();
        text.append("| Run | Outcome | Working time | Waiting for people | Stage runs | Failed attempts | Fallbacks ")
                .append("| Repairs | Rollbacks | Reopened | Approvals | Rejections | MTTR |\n")
                .append("|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        List<Duration> recoveries = new ArrayList<>();
        int completed = 0;
        int ended = 0;
        int stageRuns = 0;
        int failures = 0;
        int rollbacks = 0;
        for (Map.Entry<String, Metrics> entry : runs.entrySet()) {
            Metrics run = entry.getValue();
            text.append("| ").append(entry.getKey()).append(" | ").append(run.outcome)
                    .append(" | ").append(seconds(run.total.minus(run.waiting)))
                    .append(" | ").append(seconds(run.waiting));
            for (int figure : List.of(run.stageRuns, run.failedAttempts, run.fallbacks, run.repairs, run.rollbacks,
                    run.reopened, run.approvals, run.rejections)) {
                text.append(" | ").append(figure);
            }
            text.append(" | ").append(mean(run.recoveries)).append(" |\n");
            recoveries.addAll(run.recoveries);
            completed += run.outcome.equals("completed") ? 1 : 0;
            ended += run.outcome.equals("completed") || run.outcome.equals("failed") ? 1 : 0;
            stageRuns += run.stageRuns;
            failures += run.failedAttempts + run.repairs;
            rollbacks += run.rollbacks;
        }
        text.append("\nSuccess rate ").append(completed).append(" of ").append(ended).append(" ended runs. ")
                .append("Retries ").append(percent(failures, stageRuns)).append(" of stage runs. ")
                .append("Rollbacks ").append(percent(rollbacks, stageRuns)).append(" of stage runs. ")
                .append("MTTR ").append(mean(recoveries)).append(" over ").append(recoveries.size())
                .append(" recoveries.\n");
        return text.toString();
    }

    private static String percent(int part, int whole) {
        return whole == 0 ? "-" : Math.round(100.0 * part / whole) + "%";
    }

    private static String mean(List<Duration> durations) {
        return durations.isEmpty() ? "-"
                : seconds(durations.stream().reduce(Duration.ZERO, Duration::plus).dividedBy(durations.size()));
    }

    static String seconds(Duration duration) {
        return String.format(Locale.ROOT, "%.1fs", duration.toMillis() / 1000.0);
    }
}
