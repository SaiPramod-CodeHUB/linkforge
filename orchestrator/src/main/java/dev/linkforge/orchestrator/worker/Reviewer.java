package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.Policy;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Run;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Looks at the complete change after all lanes have joined. Earlier policy checks see one stage at
 * a time. This one sees what the run as a whole did.
 */
public final class Reviewer implements Worker {

    public record Finding(String rule, Policy.Severity severity, String path, int line) {
    }

    public record Review(int filesChanged, List<String> sensitiveChanges, List<Finding> findings) {

        public Review {
            sensitiveChanges = sensitiveChanges == null ? List.of() : sensitiveChanges;
            findings = findings == null ? List.of() : findings;
        }
    }

    private final Run run;

    public Reviewer(Run run) {
        this.run = run;
    }

    @Override
    public String name() {
        return "reviewer";
    }

    @Override
    public StageResult perform(Request request) {
        List<String> changed = run.workspace().changedFiles();
        List<String> sensitive = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();
        for (String path : changed) {
            run.policy().approvalTriggers().stream()
                    .filter(trigger -> Policy.matchesAny(trigger.paths(), path))
                    .forEach(trigger -> sensitive.add(trigger.name() + ": " + path));
            String content = request.files().get(path);
            if (content == null) {
                continue;
            }
            for (Policy.ReviewRule rule : run.policy().reviewRules()) {
                if (Policy.matches(rule.files(), path)) {
                    findings.addAll(scan(rule, path, content));
                }
            }
        }
        return StageResult.ofArtifact("review", Yaml.write(new Review(changed.size(), sensitive, findings)));
    }

    private static List<Finding> scan(Policy.ReviewRule rule, String path, String content) {
        return Pattern.compile(rule.pattern()).matcher(content).results().map(match -> new Finding(
                rule.name(), rule.severity(), path,
                (int) content.substring(0, match.start()).chars().filter(c -> c == '\n').count() + 1)).toList();
    }
}
