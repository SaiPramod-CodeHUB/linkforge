package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.worker.Verifier.Verification;
import java.util.List;

/** Joins every acceptance criterion to the tests that prove it. */
public final class ReadinessChecker implements Worker {

    public record Trace(String criterion, String text, List<String> provenBy) {

        public Trace {
            provenBy = provenBy == null ? List.of() : provenBy;
        }
    }

    public record Traceability(List<Trace> criteria, int testsPassed, List<String> openQuestions) {

        public Traceability {
            criteria = criteria == null ? List.of() : criteria;
            openQuestions = openQuestions == null ? List.of() : openQuestions;
        }
    }

    @Override
    public String name() {
        return "readiness-checker";
    }

    @Override
    public StageResult perform(Request request) {
        Spec spec = Yaml.read(request.inputs().get("spec"), Spec.class);
        Verification verification = Yaml.read(request.inputs().get("verification"), Verification.class);
        List<Trace> traces = spec.acceptanceCriteria().stream().map(criterion -> new Trace(
                criterion.id(), criterion.text(),
                verification.cases().stream()
                        .filter(test -> test.failure() == null && test.criteria().contains(criterion.id()))
                        .map(test -> test.test().replaceAll("\\(.*$", "")).distinct().toList())).toList();
        int passed = (int) verification.cases().stream().filter(test -> test.failure() == null).count();
        return StageResult.ofArtifact("traceability", Yaml.write(new Traceability(
                traces, passed, spec.openQuestions().stream().map(Spec.Question::id).toList())));
    }
}
