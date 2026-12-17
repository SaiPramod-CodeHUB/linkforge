package dev.linkforge.orchestrator.engine;

import dev.linkforge.orchestrator.model.Plan;
import dev.linkforge.orchestrator.model.Plan.Task;
import dev.linkforge.orchestrator.model.Policy;
import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageGraph;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import dev.linkforge.orchestrator.worker.ImpactAnalyzer.Affected;
import dev.linkforge.orchestrator.worker.ImpactAnalyzer.Impact;
import dev.linkforge.orchestrator.worker.ReadinessChecker.Traceability;
import dev.linkforge.orchestrator.worker.Reviewer.Review;
import dev.linkforge.orchestrator.worker.Verifier.Verification;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * The checks between stages, by the names used in pipeline.yaml. A gate returns the problems it
 * found, worded so that an agent can act on them. An empty list means the gate is open.
 */
final class Gates {

    private record Work(Run run, StageDef stage, StageResult result) {
        <T> T artifact(String name, Class<T> type) {
            return Yaml.read(result.artifacts().get(name), type);
        }
    }

    private interface Gate {
        List<String> problems(Work work);
    }

    private static final Pattern TEST = Pattern.compile("@(Test|ParameterizedTest)\\b");

    private static final Map<String, Gate> GATES = new TreeMap<>(Map.ofEntries(
            Map.entry("inputs-present", Gates::inputsPresent),
            Map.entry("upstream-approved", Gates::upstreamApproved),
            Map.entry("outputs-present", Gates::outputsPresent),
            Map.entry("spec-complete", Gates::specComplete),
            Map.entry("impact-resolved", Gates::impactResolved),
            Map.entry("plan-valid", Gates::planValid),
            Map.entry("policy", Gates::policy),
            Map.entry("task-scope", Gates::taskScope),
            Map.entry("criteria-covered", Gates::criteriaCovered),
            Map.entry("no-test-removal", Gates::noTestRemoval),
            Map.entry("tests-pass", Gates::testsPass),
            Map.entry("review-clean", Gates::reviewClean),
            Map.entry("traceable", Gates::traceable),
            Map.entry("audit-intact", Gates::auditIntact)));

    private Gates() {
    }

    /** Fails early on a typing error in pipeline.yaml instead of skipping a check. */
    static void requireKnown(StageGraph graph) {
        for (StageDef stage : graph.inOrder()) {
            List<String> names = new ArrayList<>(stage.entry());
            names.addAll(stage.exit());
            names.stream().filter(name -> !GATES.containsKey(name)).findFirst().ifPresent(name -> {
                throw new IllegalArgumentException("stage " + stage.id() + " uses unknown gate " + name);
            });
        }
    }

    /** Runs the gates in order and stops at the first that finds problems. */
    static List<String> check(List<String> names, Run run, StageDef stage, StageResult result) {
        for (String name : names) {
            List<String> problems;
            try {
                problems = GATES.get(name).problems(new Work(run, stage, result));
            } catch (Yaml.InvalidDocumentException e) {
                problems = List.of(e.getMessage());
            }
            if (!problems.isEmpty()) {
                return problems.stream().map(problem -> name + ": " + problem).toList();
            }
        }
        return List.of();
    }

    /** Policy triggers that this change sets off. */
    static List<String> approvalReasons(Run run, StageDef stage, StageResult result) {
        List<String> reasons = new ArrayList<>();
        if (stage.approval() == StageDef.Approval.ALWAYS) {
            reasons.add("every " + stage.family() + " result needs a person");
        }
        if (stage.approval() != StageDef.Approval.NEVER) {
            for (Policy.Trigger trigger : run.policy().approvalTriggers()) {
                result.changes().files().keySet().stream()
                        .filter(path -> Policy.matchesAny(trigger.paths(), path))
                        .forEach(path -> reasons.add(trigger.name() + ": " + path));
            }
        }
        return reasons;
    }

    // ---- entry ----

    private static List<String> inputsPresent(Work work) {
        Map<String, String> inputs = work.run.inputsOf(work.stage);
        return work.stage.inputs().stream().filter(name -> !inputs.containsKey(name))
                .map(name -> "input " + name + " is missing").toList();
    }

    /** Checks the log, not only the status, that a person approved exactly what is in use. */
    private static List<String> upstreamApproved(Work work) {
        List<String> problems = new ArrayList<>();
        StageGraph graph = work.run.graph();
        for (String id : graph.ancestorsOf(work.stage.id())) {
            var state = work.run.state().stage(id);
            boolean needsApproval = !approvalReasons(work.run, graph.get(id), work.run.stageResult(id)).isEmpty();
            if (state.status() != StageStatus.SUCCEEDED || (needsApproval && !state.isApproved(state.subject()))) {
                problems.add(id + " is not finished and approved");
            }
        }
        return problems;
    }

    // ---- exit ----

    private static List<String> outputsPresent(Work work) {
        return work.stage.outputs().stream()
                .filter(name -> work.result.artifacts().getOrDefault(name, "").isBlank())
                .map(name -> "artifact " + name + " is missing").toList();
    }

    private static List<String> specComplete(Work work) {
        Spec spec = work.artifact("spec", Spec.class);
        List<String> problems = new ArrayList<>();
        if (spec.title() == null || spec.problem() == null || spec.kind() == null) {
            problems.add("title, kind and problem are required");
        }
        if (spec.acceptanceCriteria().isEmpty()) {
            problems.add("there are no acceptance criteria");
        }
        if (spec.risks().isEmpty()) {
            problems.add("there are no risks");
        }
        Set<String> ids = new HashSet<>();
        spec.acceptanceCriteria().stream().filter(criterion -> !ids.add(criterion.id()))
                .forEach(criterion -> problems.add(criterion.id() + " is used twice"));
        spec.questions().stream().filter(question -> question.recommended() == null)
                .forEach(question -> problems.add(question.id() + " has no recommended answer"));
        // An agent must not answer its own questions: every answer has to match what a person gave.
        Map<?, ?> given = Yaml.read(work.run.artifact("answers"), Map.class);
        spec.questions().stream().filter(question -> !question.isOpen())
                .filter(question -> !question.answer().equals(String.valueOf(given.get(question.id()))))
                .forEach(question -> problems.add(question.id() + " has an answer that no person gave"));
        return problems;
    }

    private static List<String> impactResolved(Work work) {
        Impact impact = work.artifact("impact", Impact.class);
        if (impact.existingSystem() && impact.affected().isEmpty()) {
            return List.of("the spec names no existing type, so the effect on the system is unknown");
        }
        return impact.unknownSeeds().stream().map(seed -> "no type is called " + seed).toList();
    }

    private static List<String> planValid(Work work) {
        Plan plan = work.artifact("plan", Plan.class);
        if (plan.tasks().isEmpty()) {
            return List.of("there are no tasks");
        }
        StageGraph graph;
        try {
            graph = work.run.graph().contains("build")
                    ? work.run.graph().expand(plan)
                    : StageGraph.of(plan.tasks().stream().map(Gates::asStage).toList());
        } catch (IllegalArgumentException e) {
            return List.of(e.getMessage());
        }
        List<String> problems = new ArrayList<>();
        Set<String> covered = new HashSet<>();
        plan.tasks().forEach(task -> covered.addAll(task.criteria()));
        Spec spec = Yaml.read(work.run.artifact("spec"), Spec.class);
        spec.acceptanceCriteria().stream().filter(criterion -> !covered.contains(criterion.id()))
                .forEach(criterion -> problems.add("no task is responsible for " + criterion.id()));

        List<Task> tasks = plan.tasks();
        for (int i = 0; i < tasks.size(); i++) {
            for (int j = i + 1; j < tasks.size(); j++) {
                Task a = tasks.get(i);
                Task b = tasks.get(j);
                boolean ordered = graph.ancestorsOf(a.stageId()).contains(b.stageId())
                        || graph.ancestorsOf(b.stageId()).contains(a.stageId());
                if (!ordered && overlap(a.paths(), b.paths())) {
                    problems.add(a.id() + " and " + b.id() + " could run at the same time but write the same files");
                }
            }
        }

        Impact impact = Yaml.read(work.run.artifact("impact"), Impact.class);
        Set<String> reachable = new HashSet<>();
        impact.affected().stream().map(Affected::path).forEach(reachable::add);
        for (String path : work.run.workspace().baselineFiles()) {
            if (path.startsWith("src/main/java/") && !reachable.contains(path)) {
                tasks.stream().filter(task -> Policy.matchesAny(task.paths(), path)).forEach(task -> problems.add(
                        task.id() + " would change " + path + ", which the impact analysis did not find"));
            }
        }
        return problems;
    }

    private static StageDef asStage(Task task) {
        return new StageDef(task.stageId(), "agent", task.needs().stream().map(id -> "build:" + id).toList(),
                null, null, null, null, null, false, false);
    }

    private static boolean overlap(List<String> left, List<String> right) {
        return left.stream().anyMatch(a -> right.stream().anyMatch(b -> {
            String fixedA = fixedPart(a);
            String fixedB = fixedPart(b);
            boolean globA = !fixedA.equals(a);
            boolean globB = !fixedB.equals(b);
            if (globA && globB) {
                return fixedA.startsWith(fixedB) || fixedB.startsWith(fixedA);
            }
            return globA ? Policy.matches(a, b) : globB ? Policy.matches(b, a) : a.equals(b);
        }));
    }

    private static String fixedPart(String glob) {
        int star = glob.indexOf('*');
        return star < 0 ? glob : glob.substring(0, star);
    }

    private static List<String> policy(Work work) {
        Policy policy = work.run.policy();
        Map<String, String> files = work.result.changes().files();
        List<String> problems = new ArrayList<>();
        if (files.size() > policy.limits().maxFilesPerStage()) {
            problems.add("more than " + policy.limits().maxFilesPerStage() + " files in one stage");
        }
        files.forEach((path, content) -> {
            if (!path.matches("[\\w.@-]+(/[\\w.@-]+)*") || List.of(path.split("/")).contains("..")) {
                problems.add("unsafe path " + path);
            } else if (policy.protectedPaths().stream().anyMatch(glob -> Policy.matches(glob, path))) {
                problems.add(path + " is protected");
            } else if (!Policy.matchesAny(policy.writable().getOrDefault(work.stage.family(), List.of()), path)) {
                problems.add(work.stage.family() + " stages may not write " + path);
            } else if (Policy.matchesAny(policy.appendOnlyPaths(), path)
                    && work.run.workspace().baselineFiles().contains(path)
                    && !content.equals(work.run.workspace().baselineFile(path))) {
                problems.add(path + " is already released and can only be followed by a new file");
            }
            for (Policy.ContentRule rule : policy.deniedContent()) {
                if (Pattern.compile(rule.pattern()).matcher(content).find()) {
                    problems.add(path + " contains denied content: " + rule.name());
                }
            }
        });
        return problems;
    }

    private static List<String> taskScope(Work work) {
        Task task = work.run.task(work.stage.id());
        List<String> problems = new ArrayList<>();
        if (work.result.changes().isEmpty()) {
            problems.add(task.id() + " changed nothing");
        }
        work.result.changes().files().keySet().stream().filter(path -> !Policy.matchesAny(task.paths(), path))
                .forEach(path -> problems.add(path + " is outside the approved paths of " + task.id()));
        return problems;
    }

    private static List<String> criteriaCovered(Work work) {
        String tests = String.join("\n", work.result.changes().files().values());
        Spec spec = Yaml.read(work.run.artifact("spec"), Spec.class);
        return spec.acceptanceCriteria().stream()
                .filter(criterion -> !tests.contains("@Tag(\"" + criterion.id() + "\")"))
                .map(criterion -> "no test is tagged " + criterion.id()).toList();
    }

    private static List<String> noTestRemoval(Work work) {
        List<String> problems = new ArrayList<>();
        work.result.changes().files().forEach((path, content) -> {
            String before = work.run.workspace().baselineFile(path);
            if (before != null && TEST.matcher(content).results().count() < TEST.matcher(before).results().count()) {
                problems.add(path + " has fewer tests than before");
            }
        });
        return problems;
    }

    private static List<String> testsPass(Work work) {
        Verification verification = work.artifact("verification", Verification.class);
        List<String> problems = new ArrayList<>();
        verification.compileErrors().forEach(path -> problems.add(path + " does not compile"));
        verification.failures().forEach(test ->
                problems.add(test.test() + " " + test.criteria() + " failed: " + test.failure()));
        if (problems.isEmpty() && verification.tests() == 0) {
            problems.add("no tests ran");
        }
        return problems;
    }

    private static List<String> reviewClean(Work work) {
        return work.artifact("review", Review.class).findings().stream()
                .filter(finding -> finding.severity() == Policy.Severity.block)
                .map(finding -> finding.rule() + " in " + finding.path() + ":" + finding.line()).toList();
    }

    private static List<String> traceable(Work work) {
        Traceability trace = work.artifact("traceability", Traceability.class);
        List<String> problems = new ArrayList<>();
        trace.criteria().stream().filter(criterion -> criterion.provenBy().isEmpty())
                .forEach(criterion -> problems.add(criterion.criterion() + " has no passing test"));
        trace.openQuestions().forEach(question -> problems.add(question + " is still open"));
        return problems;
    }

    private static List<String> auditIntact(Work work) {
        return work.run.log().findTampering().map(List::of).orElse(List.of());
    }
}
