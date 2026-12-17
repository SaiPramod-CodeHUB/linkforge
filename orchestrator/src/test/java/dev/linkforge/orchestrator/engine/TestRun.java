package dev.linkforge.orchestrator.engine;

import dev.linkforge.orchestrator.model.ChangeSet;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Event;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.run.RunState;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import dev.linkforge.orchestrator.worker.Verifier.TestCase;
import dev.linkforge.orchestrator.worker.Verifier.Verification;
import dev.linkforge.orchestrator.worker.Worker;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * A run with the real engine, pipeline, policy, gates and git, a scripted agent, and a build that
 * only pretends. The small system has tasks A and B in parallel and C after both.
 */
final class TestRun implements AutoCloseable {

    interface Behaviour {
        StageResult perform(Worker.Request request) throws Worker.WorkerException, InterruptedException;
    }

    static final String SPEC = """
            title: Sample
            kind: greenfield
            problem: Something is missing.
            questions: []
            parameters: { limit: "%s" }
            acceptanceCriteria:
              - { id: X-1, text: one }
              - { id: X-2, text: two }
            risks:
              - { risk: some, mitigation: tests }
            """;

    static final String PLAN = """
            tasks:
              - { id: A, title: a, paths: [src/main/A.java], criteria: [X-1], parameters: { limit: "%s" } }
              - { id: B, title: b, paths: [src/main/B.java], criteria: [X-2] }
              - { id: C, title: c, needs: [A, B], paths: [src/main/C.java] }
            """;

    final Path home;
    final Run run;
    final Map<String, Behaviour> agent = new HashMap<>();
    final Map<String, Behaviour> fallback = new HashMap<>();
    final List<Worker.Request> calls = new CopyOnWriteArrayList<>();
    Behaviour build = request -> verification();

    TestRun(Path home) throws IOException {
        this(home, null, "");
    }

    /** @param policyChange "from=>to" replaced in policy.yaml, or empty */
    TestRun(Path home, Path base, String policyChange) throws IOException {
        this.home = home;
        Path config = Files.createDirectories(home.resolve("config"));
        String policy = Files.readString(Path.of("../config/policy.yaml")).replace("backoffMillis: 250", "backoffMillis: 1");
        if (!policyChange.isEmpty()) {
            String[] change = policyChange.split("=>");
            if (!policy.contains(change[0])) {
                throw new IllegalArgumentException("policy.yaml has no " + change[0]);
            }
            policy = policy.replace(change[0], change[1]);
        }
        Files.writeString(config.resolve("policy.yaml"), policy);
        Files.copy(Path.of("../config/pipeline.yaml"), config.resolve("pipeline.yaml"));
        run = Run.create(home.resolve("runs"), "sample", "please", base, config, "recorded", Clock.systemUTC());

        agent.put("requirements", request -> artifact("spec", SPEC.formatted("1")));
        agent.put("design", request -> artifact("design", "a design"));
        agent.put("plan", request -> artifact("plan", PLAN.formatted(limitIn(request))));
        agent.put("build:A", request -> file("src/main/A.java", "class A { int limit = " + limitIn(request) + "; }"));
        agent.put("build:B", request -> file("src/main/B.java", "class B { }"));
        agent.put("build:C", request -> file("src/main/C.java", "class C { }"));
        agent.put("tests", request -> file("src/test/SampleTest.java",
                "class SampleTest { @Tag(\"X-1\") @Test void a() { } @Tag(\"X-2\") @Test void b() { } }"));
        agent.put("docs", request -> file("README.md", "limit " + limitIn(request)));
    }

    static StageResult artifact(String name, String content) {
        return StageResult.ofArtifact(name, content);
    }

    static StageResult file(String path, String content) {
        return new StageResult(Map.of(), ChangeSet.of(Map.of(path, content)), List.of(), 0);
    }

    /** A build report in which the named criteria fail and the others pass. */
    static StageResult verification(String... failing) {
        List<TestCase> cases = List.of("X-1", "X-2").stream().map(criterion -> new TestCase(
                "SampleTest." + criterion, List.of(criterion),
                List.of(failing).contains(criterion) ? "expected 1 but was 2" : null)).toList();
        return artifact("verification", Yaml.write(new Verification(failing.length == 0, 2, List.of(), cases)));
    }

    private static String limitIn(Worker.Request request) {
        String source = request.inputs().getOrDefault("task", request.inputs().get("spec"));
        var matcher = Pattern.compile("limit: \"?(\\d+)").matcher(source);
        return matcher.find() ? matcher.group(1) : "none";
    }

    Engine engine() {
        return new Engine(run, new Workers(run, scripted("agent", agent), scripted("fallback", fallback))
                .withTool("verify", scripted("build", Map.of("verify", request -> build.perform(request)))));
    }

    private Worker scripted(String name, Map<String, Behaviour> behaviours) {
        return new Worker() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public StageResult perform(Request request) throws WorkerException, InterruptedException {
                calls.add(request);
                // Without a behaviour of its own, the fallback agent does what the agent does.
                String stage = request.stage().id();
                Behaviour behaviour = behaviours.getOrDefault(stage, agent.get(stage));
                if (behaviour == null) {
                    throw new WorkerException(name + " cannot do " + request.stage().id());
                }
                return behaviour.perform(request);
            }
        };
    }

    /** Approves everything until the run ends or waits at the given stage. */
    RunState.Status advanceTo(String stage) {
        RunState.Status status = engine().advance();
        while (status == RunState.Status.PAUSED && !run.waiting().contains(stage)) {
            run.waiting().forEach(waiting -> run.approve(waiting, "tester", null));
            status = engine().advance();
        }
        return status;
    }

    RunState.Status finish() {
        return advanceTo("");
    }

    long callsTo(String stage) {
        return calls.stream().filter(call -> call.stage().id().equals(stage)).count();
    }

    long count(Event.Type type) {
        return run.log().all().stream().filter(event -> event.type() == type).count();
    }

    StageStatus statusOf(String stage) {
        return run.state().stage(stage).status();
    }

    String fileNow(String path) throws IOException {
        Path file = run.workspace().root().resolve(path);
        return Files.exists(file) ? Files.readString(file) : null;
    }

    String lastFailure() {
        return run.log().all().getLast().text("reason");
    }

    @Override
    public void close() {
        run.close();
    }
}
