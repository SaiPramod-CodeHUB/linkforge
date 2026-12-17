package dev.linkforge.orchestrator.model;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a worker hands back. Nothing in it takes effect until the exit gates pass and any needed
 * approval is given.
 */
public record StageResult(
        Map<String, String> artifacts, ChangeSet changes, List<Decision> decisions, long tokens) {

    /** A choice worth explaining later, with what was turned down. */
    public record Decision(String choice, String because, String insteadOf) {
    }

    public StageResult {
        artifacts = artifacts == null ? Map.of() : new TreeMap<>(artifacts);
        changes = changes == null ? ChangeSet.NONE : changes;
        decisions = Lists.orEmpty(decisions);
    }

    public static StageResult ofArtifact(String name, String content) {
        return new StageResult(Map.of(name, content), ChangeSet.NONE, List.of(), 0);
    }

    /** What an approval is bound to. Decisions and token counts do not change the work itself. */
    public String subjectHash() {
        return Hash.of(Yaml.json(Map.of("artifacts", artifacts, "files", changes.files())));
    }
}
