package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.worker.ReadinessChecker.Traceability;
import dev.linkforge.orchestrator.worker.Reviewer.Review;
import java.util.List;

/** Writes the release notes that a person approves. It tags nothing and deploys nothing. */
public final class Releaser implements Worker {

    private final Run run;

    public Releaser(Run run) {
        this.run = run;
    }

    @Override
    public String name() {
        return "releaser";
    }

    @Override
    public StageResult perform(Request request) {
        Spec spec = Yaml.read(request.inputs().get("spec"), Spec.class);
        Traceability trace = Yaml.read(request.inputs().get("traceability"), Traceability.class);
        Review review = Yaml.read(run.artifact("review"), Review.class);
        StringBuilder notes = new StringBuilder("# " + spec.title() + "\n\n" + spec.problem().strip() + "\n\n");
        notes.append("## Proven by tests\n\n");
        trace.criteria().forEach(criterion -> notes.append("- **").append(criterion.criterion()).append("** ")
                .append(criterion.text()).append(" (").append(criterion.provenBy().size()).append(" tests)\n"));
        notes.append("\n").append(trace.testsPassed()).append(" tests passed, ")
                .append(review.filesChanged()).append(" files changed.\n");
        section(notes, "Needs care when deploying", review.sensitiveChanges());
        section(notes, "Review notes", review.findings().stream()
                .map(finding -> finding.rule() + " in " + finding.path() + ":" + finding.line()).toList());
        section(notes, "Known risks", spec.risks().stream()
                .map(risk -> risk.risk() + " Mitigation: " + risk.mitigation()).toList());
        section(notes, "Assumptions", spec.assumptions());
        section(notes, "Not included", spec.outOfScope());
        return StageResult.ofArtifact("release-notes", notes.toString());
    }

    private static void section(StringBuilder notes, String title, List<String> items) {
        if (!items.isEmpty()) {
            notes.append("\n## ").append(title).append("\n\n");
            items.forEach(item -> notes.append("- ").append(item).append('\n'));
        }
    }
}
