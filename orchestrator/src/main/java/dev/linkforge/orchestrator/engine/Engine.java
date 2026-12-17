package dev.linkforge.orchestrator.engine;

import dev.linkforge.orchestrator.model.ChangeSet;
import dev.linkforge.orchestrator.model.Hash;
import dev.linkforge.orchestrator.model.Plan;
import dev.linkforge.orchestrator.model.Policy;
import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageGraph;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Event;
import dev.linkforge.orchestrator.run.Event.Type;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.run.RunState;
import dev.linkforge.orchestrator.run.RunState.Stage;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import dev.linkforge.orchestrator.worker.Verifier.Verification;
import dev.linkforge.orchestrator.worker.Worker;
import dev.linkforge.orchestrator.worker.Worker.WorkerException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Moves a run forward until it finishes, fails or needs a person.
 *
 * <p>Each turn looks at the recorded state, starts every stage whose dependencies are done, and
 * handles one result. Workers run in parallel, but only this thread records events and commits
 * files, so there is one writer and no locking. All progress is in the event log, so a new engine
 * can continue where a stopped or crashed one left off.
 */
public final class Engine {

    private record Completion(StageDef stage, String fingerprint, StageResult result, String error) {
    }

    private final Run run;
    private final Workers workers;
    private final Policy.Limits limits;
    private final BlockingQueue<Completion> completions = new LinkedBlockingQueue<>();
    private final Set<String> inFlight = new HashSet<>();

    public Engine(Run run, Workers workers) {
        this.run = run;
        this.workers = workers;
        this.limits = run.policy().limits();
        Gates.requireKnown(run.graph());
    }

    /** Blocks until the run completes, fails, stops or has nothing left to do without a person. */
    public RunState.Status advance() {
        if (isOver()) {
            return state().status();
        }
        recover();
        String stopReason = null;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            while (!isOver()) {
                stopReason = stopReason == null ? reasonToStop() : stopReason;
                if (stopReason == null) {
                    StageGraph graph = run.graph();
                    discardOrphans(graph);
                    invalidateOutdated(graph);
                    if (publishApproved(graph)) {
                        continue; // Published work can make later stages out of date, so look again.
                    }
                    startReady(graph, executor);
                }
                if (isOver()) {
                    break;
                }
                if (inFlight.isEmpty()) {
                    settle(stopReason);
                    return state().status();
                }
                Completion completion = completions.poll(200, TimeUnit.MILLISECONDS);
                if (completion != null) {
                    inFlight.remove(completion.stage().id());
                    handle(completion);
                }
            }
            executor.shutdownNow();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return state().status();
    }

    private void recover() {
        if (run.log().all().stream().anyMatch(event -> event.type() == Type.STAGE_STARTED)) {
            record(Type.RUN_RESUMED, null, Map.of());
        }
        state().stages().forEach((id, stage) -> {
            if (stage.status() == StageStatus.RUNNING) {
                record(Type.STAGE_INTERRUPTED, id, Map.of());
            }
        });
    }

    private String reasonToStop() {
        if (run.consumeStopRequest()) {
            return "a person asked the run to stop";
        }
        if (state().tokens() > limits.maxTokens()) {
            return "the token budget of " + limits.maxTokens() + " is used up";
        }
        if (state().activeTime(run.clock().instant()).toMinutes() >= limits.maxRunMinutes()) {
            return "the time budget of " + limits.maxRunMinutes() + " minutes is used up";
        }
        return null;
    }

    private void settle(String stopReason) {
        StageGraph graph = run.graph();
        List<String> waiting = run.waiting();
        if (graph.inOrder().stream().allMatch(this::isDone)) {
            run.workspace().tag("release");
            record(Type.RUN_COMPLETED, null, Map.of("commit", run.workspace().head()));
        } else if (stopReason != null) {
            record(Type.RUN_STOPPED, null, Map.of("reason", stopReason));
        } else if (!waiting.isEmpty()) {
            record(Type.RUN_PAUSED, null, Map.of("waitingFor", waiting));
        } else {
            fail("no stage can make progress");
        }
    }

    // ---- keeping finished work in step with its inputs ----

    /** A new plan may have dropped a task. Its files must not stay behind. */
    private void discardOrphans(StageGraph graph) {
        if (graph.contains("build") || !isDone(graph.get("plan"))) {
            return;
        }
        List<String> orphans = state().stages().entrySet().stream()
                .filter(entry -> !graph.contains(entry.getKey()) && entry.getValue().changes() != null)
                .map(Map.Entry::getKey).toList();
        if (!orphans.isEmpty()) {
            rollBack(orphans, "the new plan no longer has this task");
        }
    }

    /**
     * Reopens stages whose inputs changed since they ran. A stage is judged only once everything
     * before it has settled. If upstream work is redone and comes out the same, the hashes match
     * and nothing after it is repeated.
     */
    private void invalidateOutdated(StageGraph graph) {
        for (StageDef stage : graph.inOrder()) {
            Stage current = state().stage(stage.id());
            boolean judged = current.status() != StageStatus.PENDING && current.status() != StageStatus.RUNNING;
            if (!judged || !everythingBeforeIsDone(stage, graph)) {
                continue;
            }
            Map<String, String> now = Run.hashAll(run.inputsOf(stage));
            if (!now.equals(current.inputs())) {
                Set<String> names = new TreeSet<>(now.keySet());
                names.addAll(current.inputs().keySet());
                names.removeIf(name -> Objects.equals(now.get(name), current.inputs().get(name)));
                record(Type.STAGE_INVALIDATED, stage.id(), Map.of("changedInputs", List.copyOf(names)));
                withdrawRequestsAfter(stage, graph);
            }
        }
    }

    /**
     * A person must not be asked to approve, and must not have approved, work whose foundation is
     * being redone. Finished stages are left alone here: they may turn out to be still correct.
     */
    private void withdrawRequestsAfter(StageDef reopened, StageGraph graph) {
        for (StageDef later : graph.inOrder()) {
            StageStatus status = state().stage(later.id()).status();
            boolean undecided = status == StageStatus.AWAITING_APPROVAL || status == StageStatus.AWAITING_ANSWERS
                    || status == StageStatus.APPROVED;
            if (undecided && graph.ancestorsOf(later.id()).contains(reopened.id())) {
                record(Type.STAGE_INVALIDATED, later.id(), Map.of("changedInputs", List.of(reopened.id())));
            }
        }
    }

    // ---- starting work ----

    private void startReady(StageGraph graph, ExecutorService executor) {
        for (StageDef stage : graph.inOrder()) {
            if (stage.template() || inFlight.size() >= limits.maxParallel()
                    || state().stage(stage.id()).status() != StageStatus.PENDING || !everythingBeforeIsDone(stage, graph)) {
                continue;
            }
            List<String> problems = Gates.check(stage.entry(), run, stage, null);
            if (!problems.isEmpty()) {
                fail(stage.id() + " could not start: " + String.join(", ", problems));
                return;
            }
            start(stage, executor);
        }
    }

    private void start(StageDef stage, ExecutorService executor) {
        Stage current = state().stage(stage.id());
        Map<String, String> inputs = run.inputsOf(stage);
        Map<String, String> hashes = Run.hashAll(inputs);
        String fingerprint = Hash.of(Yaml.json(hashes));
        Worker worker = workers.forStage(stage, current.onFallback());
        record(Type.STAGE_STARTED, stage.id(), Map.of(
                "worker", worker.name(),
                "fingerprint", fingerprint,
                "inputs", hashes,
                "attempt", current.failures() + 1,
                "revision", current.feedback().size() + 1));

        Worker.Request request = new Worker.Request(state().scenario(), stage, current.feedback().size() + 1,
                inputs, current.feedback(), currentFiles());
        long delay = current.failures() == 0 ? 0 : limits.backoffMillis() << (current.failures() - 1);
        inFlight.add(stage.id());
        executor.submit(() -> {
            Future<StageResult> work = executor.submit(() -> {
                Thread.sleep(delay);
                return worker.perform(request);
            });
            completions.add(await(stage, fingerprint, work));
        });
    }

    private Completion await(StageDef stage, String fingerprint, Future<StageResult> work) {
        try {
            StageResult result = work.get(limits.maxStageSeconds(), TimeUnit.SECONDS);
            return new Completion(stage, fingerprint, result, null);
        } catch (TimeoutException e) {
            return new Completion(stage, fingerprint, null, "no result after " + limits.maxStageSeconds() + " seconds");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            return new Completion(stage, fingerprint, null,
                    cause instanceof WorkerException ? cause.getMessage() : cause.toString());
        } catch (InterruptedException e) {
            return new Completion(stage, fingerprint, null, "interrupted");
        } finally {
            work.cancel(true);
        }
    }

    /** A copy, so workers never hold a path into the live workspace. Binary files are left out. */
    private Map<String, String> currentFiles() {
        Map<String, String> files = new TreeMap<>();
        for (String path : run.workspace().files()) {
            try {
                files.put(path, Files.readString(run.workspace().root().resolve(path)));
            } catch (MalformedInputException binary) {
                continue;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return files;
    }

    // ---- handling results ----

    private void handle(Completion completion) {
        StageDef stage = completion.stage();
        if (completion.error() != null) {
            attemptFailed(stage, "error", List.of(completion.error()), 0);
            return;
        }
        if (!completion.fingerprint().equals(Hash.of(Yaml.json(Run.hashAll(run.inputsOf(stage)))))) {
            record(Type.STAGE_DISCARDED, stage.id(), Map.of("reason", "its inputs changed while it was running"));
            return;
        }
        StageResult result = completion.result();
        List<String> problems = Gates.check(stage.exit(), run, stage, result);
        if (!problems.isEmpty() && stage.repair()) {
            repair(stage, Yaml.read(result.artifacts().get("verification"), Verification.class), problems);
        } else if (!problems.isEmpty()) {
            attemptFailed(stage, "gate", problems, result.tokens());
        } else if (hasOpenQuestions(result)) {
            record(Type.CLARIFICATION_REQUESTED, stage.id(), Map.of(
                    "result", run.store(Yaml.json(result)), "tokens", result.tokens(),
                    "questions", openQuestions(result)));
        } else {
            requestApprovalOrPublish(stage, result);
        }
    }

    private void requestApprovalOrPublish(StageDef stage, StageResult result) {
        List<String> reasons = Gates.approvalReasons(run, stage, result);
        String subject = result.subjectHash();
        if (reasons.isEmpty()) {
            publish(stage, result, result.tokens());
        } else if (state().stage(stage.id()).isApproved(subject)) {
            record(Type.APPROVAL_REUSED, stage.id(), Map.of("subject", subject));
            publish(stage, result, result.tokens());
        } else {
            record(Type.APPROVAL_REQUESTED, stage.id(), Map.of(
                    "subject", subject, "reasons", reasons,
                    "result", run.store(Yaml.json(result)), "tokens", result.tokens()));
        }
    }

    /** Publishes one stage at a time, because it can change the graph and the inputs of others. */
    private boolean publishApproved(StageGraph graph) {
        for (StageDef stage : graph.inOrder()) {
            if (state().stage(stage.id()).status() == StageStatus.APPROVED) {
                publish(stage, run.stageResult(stage.id()), 0);
                return true;
            }
        }
        return false;
    }

    /** The only place where work takes effect. */
    private void publish(StageDef stage, StageResult result, long tokens) {
        Map<String, Object> data = new HashMap<>();
        if (!result.changes().isEmpty()) {
            Map<String, ChangeSet> layers = new LinkedHashMap<>(run.layers());
            layers.put(stage.id(), result.changes());
            List<ChangeSet> ordered = run.graph().inOrder().stream()
                    .map(each -> layers.get(each.id())).filter(Objects::nonNull).toList();
            data.put("commit", run.workspace().materialize(ordered, commitMessage(stage, result)));
            data.put("changes", run.store(Yaml.json(result.changes())));
            data.put("files", List.copyOf(result.changes().files().keySet()));
        }
        Map<String, String> artifacts = new TreeMap<>();
        result.artifacts().forEach((name, content) -> artifacts.put(name, run.store(content)));
        data.put("artifacts", artifacts);
        data.put("result", run.store(Yaml.json(result)));
        data.put("subject", result.subjectHash());
        data.put("decisions", result.decisions().stream().map(StageResult.Decision::choice).toList());
        data.put("tokens", tokens);
        record(Type.STAGE_SUCCEEDED, stage.id(), data);
    }

    private String commitMessage(StageDef stage, StageResult result) {
        String title = stage.family().equals("build") ? run.task(stage.id()).title() : stage.id();
        return stage.id() + ": " + title + "\n\nRun: " + run.id()
                + "\nResult: " + Hash.brief(result.subjectHash());
    }

    private boolean hasOpenQuestions(StageResult result) {
        return !openQuestions(result).isEmpty();
    }

    private static List<String> openQuestions(StageResult result) {
        String spec = result.artifacts().get("spec");
        return spec == null ? List.of()
                : Yaml.read(spec, Spec.class).openQuestions().stream().map(Spec.Question::id).toList();
    }

    // ---- recovering from failure ----

    private void attemptFailed(StageDef stage, String kind, List<String> reasons, long tokens) {
        record(Type.ATTEMPT_FAILED, stage.id(), Map.of("kind", kind, "reasons", reasons, "tokens", tokens));
        Stage current = state().stage(stage.id());
        if (current.feedback().size() >= limits.maxRevisions()) {
            fail(stage.id() + " was sent back too often: " + String.join(", ", reasons));
        } else if (current.failures() >= limits.maxAttempts()) {
            if (current.onFallback() || !workers.hasFallback(stage)) {
                fail(stage.id() + " failed " + current.failures() + " times: " + String.join(", ", reasons));
            } else {
                record(Type.FALLBACK_ENGAGED, stage.id(), Map.of("after", current.failures()));
            }
        }
    }

    /**
     * Sends failed tests back to the tasks that caused them. A failing test is never reopened,
     * because an agent must not fix a failure by changing the test that found it. Test code that
     * does not compile has found nothing yet, so that goes back to its own author.
     */
    private void repair(StageDef stage, Verification verification, List<String> problems) {
        List<String> targets = culprits(verification);
        if (targets.isEmpty()) {
            fail("no task can be held responsible for: " + String.join(", ", problems));
        } else if (state().repairCycles() >= limits.maxRepairCycles()) {
            fail("tests still fail after " + state().repairCycles() + " repairs: " + String.join(", ", problems));
        } else {
            record(Type.REPAIR_REQUESTED, stage.id(), Map.of("targets", targets, "evidence", problems));
            rollBack(targets, "its work failed verification");
        }
    }

    private List<String> culprits(Verification verification) {
        Set<String> targets = new TreeSet<>();
        Map<String, ChangeSet> layers = run.layers();
        for (String path : verification.compileErrors()) {
            layers.forEach((owner, layer) -> {
                if (layer.files().containsKey(path)) {
                    targets.add(owner);
                }
            });
        }
        List<Plan.Task> tasks = Yaml.read(run.artifact("plan"), Plan.class).tasks();
        Set<String> failed = new HashSet<>();
        verification.failures().forEach(test -> failed.addAll(test.criteria()));
        tasks.stream().filter(task -> task.criteria().stream().anyMatch(failed::contains))
                .forEach(task -> targets.add(task.stageId()));
        if (targets.isEmpty()) {
            // An older test broke. Suspect every task that changed code which already existed.
            List<String> existing = run.workspace().baselineFiles();
            layers.forEach((owner, layer) -> {
                if (owner.startsWith("build:") && layer.files().keySet().stream().anyMatch(existing::contains)) {
                    targets.add(owner);
                }
            });
        }
        return List.copyOf(targets);
    }

    private void rollBack(List<String> stages, String reason) {
        List<ChangeSet> remaining = run.layers().entrySet().stream()
                .filter(layer -> !stages.contains(layer.getKey())).map(Map.Entry::getValue).toList();
        String commit = run.workspace().materialize(
                remaining, "rollback: " + String.join(", ", stages) + "\n\n" + reason + "\nRun: " + run.id());
        for (String stage : stages) {
            if (state().stage(stage).changes() != null) {
                record(Type.CHANGES_ROLLED_BACK, stage, Map.of("commit", commit, "reason", reason));
            }
        }
    }

    /** Ends the run and leaves the workspace exactly as it was before the run. */
    private void fail(String reason) {
        List<String> changed = state().stages().entrySet().stream()
                .filter(entry -> entry.getValue().changes() != null).map(Map.Entry::getKey).toList();
        if (!changed.isEmpty()) {
            rollBack(changed, "the run failed");
        }
        boolean restored = run.workspace().hash().equals(run.workspace().baselineHash());
        record(Type.RUN_FAILED, null, Map.of("reason", reason, "baselineRestored", restored));
    }

    // ---- small helpers ----

    /** Direct dependencies are not enough: one of them may itself be waiting for a change above it. */
    private boolean everythingBeforeIsDone(StageDef stage, StageGraph graph) {
        return graph.ancestorsOf(stage.id()).stream().allMatch(id -> state().stage(id).status() == StageStatus.SUCCEEDED);
    }

    private boolean isDone(StageDef stage) {
        return state().stage(stage.id()).status() == StageStatus.SUCCEEDED;
    }

    private boolean isOver() {
        return state().status() == RunState.Status.COMPLETED || state().status() == RunState.Status.FAILED;
    }

    private RunState state() {
        return run.state();
    }

    private Event record(Type type, String stage, Map<String, Object> data) {
        return run.record(type, stage, "engine", data);
    }
}
