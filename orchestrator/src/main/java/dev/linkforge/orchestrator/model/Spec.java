package dev.linkforge.orchestrator.model;

import java.util.List;
import java.util.Map;

/** A request turned into an engineering problem: what is wanted, what is unclear, how it is judged. */
public record Spec(
        String title,
        Kind kind,
        String problem,
        List<String> outOfScope,
        List<String> assumptions,
        List<Question> questions,
        Map<String, String> parameters,
        List<Criterion> acceptanceCriteria,
        List<Risk> risks,
        List<String> impactSeeds) {

    public enum Kind { greenfield, brownfield }

    /** @param answer blank until a person answers. Agents may recommend but not decide */
    public record Question(
            String id, String question, String whyItMatters, List<String> options, String recommended, String answer) {

        public boolean isOpen() {
            return answer == null || answer.isBlank();
        }
    }

    public record Criterion(String id, String text) {
    }

    public record Risk(String risk, String mitigation) {
    }

    public Spec {
        outOfScope = Lists.orEmpty(outOfScope);
        assumptions = Lists.orEmpty(assumptions);
        questions = Lists.orEmpty(questions);
        parameters = parameters == null ? Map.of() : parameters;
        acceptanceCriteria = Lists.orEmpty(acceptanceCriteria);
        risks = Lists.orEmpty(risks);
        impactSeeds = Lists.orEmpty(impactSeeds);
    }

    public List<Question> openQuestions() {
        return questions.stream().filter(Question::isOpen).toList();
    }
}
