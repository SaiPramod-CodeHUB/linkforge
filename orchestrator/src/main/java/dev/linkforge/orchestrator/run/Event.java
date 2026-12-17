package dev.linkforge.orchestrator.run;

import dev.linkforge.orchestrator.model.Hash;
import dev.linkforge.orchestrator.model.Yaml;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One line of the audit log. Each event carries the hash of the one before it, so changing or
 * removing a line breaks every later link.
 *
 * @param actor "engine", a worker name, or "human:name"
 */
public record Event(
        long seq, String at, Type type, String stage, String actor, Map<String, Object> data, String previous,
        String hash) {

    public enum Type {
        RUN_STARTED, RUN_RESUMED, RUN_PAUSED, RUN_STOPPED, RUN_COMPLETED, RUN_FAILED,
        INPUT_SET,
        STAGE_STARTED, STAGE_INTERRUPTED, STAGE_DISCARDED, STAGE_SUCCEEDED, STAGE_INVALIDATED,
        ATTEMPT_FAILED, FALLBACK_ENGAGED, REPAIR_REQUESTED, CHANGES_ROLLED_BACK,
        CLARIFICATION_REQUESTED, APPROVAL_REQUESTED, APPROVAL_GRANTED, APPROVAL_REJECTED, APPROVAL_REUSED
    }

    static Event next(Event last, Instant at, Type type, String stage, String actor, Map<String, Object> data) {
        long seq = last == null ? 1 : last.seq + 1;
        String previous = last == null ? "" : last.hash;
        Map<String, Object> sorted = new TreeMap<>(data);
        Event unsigned = new Event(seq, at.toString(), type, stage, actor, sorted, previous, "");
        return new Event(seq, at.toString(), type, stage, actor, sorted, previous, unsigned.computeHash());
    }

    String computeHash() {
        return Hash.of(Yaml.json(new Event(seq, at, type, stage, actor, data, previous, "")));
    }

    public Instant time() {
        return Instant.parse(at);
    }

    public String text(String key) {
        Object value = data.get(key);
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    public List<String> list(String key) {
        return (List<String>) data.getOrDefault(key, List.of());
    }

    @SuppressWarnings("unchecked")
    public Map<String, String> map(String key) {
        return (Map<String, String>) data.getOrDefault(key, Map.of());
    }
}
