package dev.linkforge.orchestrator.run;

import dev.linkforge.orchestrator.model.ChangeSet;
import dev.linkforge.orchestrator.model.Hash;
import dev.linkforge.orchestrator.model.Plan;
import dev.linkforge.orchestrator.model.Policy;
import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageGraph;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.RunState.Stage;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * One delivery run on disk: its event log, its content store and its workspace. Opening a run
 * locks it, so the engine and a person at another terminal cannot both change it.
 */
public final class Run implements AutoCloseable {

    public record Pipeline(List<StageDef> stages) {
    }

    private final String id;
    private final Path directory;
    private final EventLog log;
    private final RunState state = new RunState();
    private final Workspace workspace;
    private final Policy policy;
    private final StageGraph template;
    private final Clock clock;
    private final FileChannel lockFile;

    private Run(Path directory, Workspace workspace, Clock clock) throws IOException {
        this.id = directory.getFileName().toString();
        this.directory = directory;
        this.workspace = workspace;
        this.clock = clock;
        this.lockFile = lock(directory.resolve("lock"));
        this.log = new EventLog(directory.resolve("events.jsonl"), clock);
        log.all().forEach(state::apply);
        this.policy = Yaml.read(Files.readString(directory.resolve("policy.yaml")), Policy.class);
        this.template = StageGraph.of(
                Yaml.read(Files.readString(directory.resolve("pipeline.yaml")), Pipeline.class).stages());
    }

    /**
     * @param base directory that the work starts from, or null for a new system
     * @param agent which kind of agent works on this run, kept so that later commands use the same
     */
    public static Run create(
            Path runs, String scenario, String request, Path base, Path config, String agent, Clock clock) {
        try {
            Files.createDirectories(runs);
            int number = 1;
            while (Files.exists(runs.resolve(scenario + "-" + number))) {
                number++;
            }
            Path directory = Files.createDirectories(runs.resolve(scenario + "-" + number));
            Files.createDirectories(directory.resolve("objects"));
            for (String file : List.of("policy.yaml", "pipeline.yaml")) {
                Files.copy(config.resolve(file), directory.resolve(file));
            }
            Workspace workspace = Workspace.create(directory.resolve("workspace"), base);
            Run run = new Run(directory, workspace, clock);
            run.record(Event.Type.RUN_STARTED, null, "engine", Map.of(
                    "scenario", scenario,
                    "agent", agent,
                    "baseline", workspace.baselineHash(),
                    "policy", Hash.of(Files.readString(directory.resolve("policy.yaml"))),
                    "pipeline", Hash.of(Files.readString(directory.resolve("pipeline.yaml")))));
            run.setInput("request", request, "human:requester");
            run.setInput("answers", "{}\n", "engine");
            return run;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static Run open(Path directory, Clock clock) {
        if (!Files.exists(directory.resolve("events.jsonl"))) {
            throw new IllegalArgumentException("no run at " + directory);
        }
        try {
            return new Run(directory, Workspace.open(directory.resolve("workspace")), clock);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static FileChannel lock(Path file) throws IOException {
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock();
            if (lock != null) {
                return channel;
            }
        } catch (OverlappingFileLockException heldByThisProcess) {
            // Falls through to the same answer.
        }
        channel.close();
        throw new IllegalStateException("this run is in use by another process");
    }

    // ---- events ----

    public Event record(Event.Type type, String stage, String actor, Map<String, Object> data) {
        Event event = log.append(type, stage, actor, data);
        state.apply(event);
        return event;
    }

    public void setInput(String name, String content, String actor) {
        record(Event.Type.INPUT_SET, null, actor, Map.of("name", name, "content", store(content)));
    }

    // ---- decisions that only people make ----

    public void approve(String stageId, String person, String note) {
        Stage stage = requireWaiting(stageId, StageStatus.AWAITING_APPROVAL);
        record(Event.Type.APPROVAL_GRANTED, stageId, human(person),
                Map.of("subject", stage.subject(), "note", note == null ? "" : note));
    }

    public void reject(String stageId, String person, String reason) {
        Stage stage = requireWaiting(stageId, StageStatus.AWAITING_APPROVAL);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("a rejection needs a reason, because the agent works from it");
        }
        record(Event.Type.APPROVAL_REJECTED, stageId, human(person),
                Map.of("subject", stage.subject(), "reason", reason));
    }

    /** Adds or changes answers. Work that depends on a changed answer becomes out of date. */
    public void answer(Map<String, String> answers, String person) {
        requireActive();
        Spec spec = Yaml.read(stageResult("requirements").artifacts().get("spec"), Spec.class);
        List<String> known = spec.questions().stream().map(Spec.Question::id).toList();
        answers.forEach((question, answer) -> {
            if (!known.contains(question)) {
                throw new IllegalArgumentException("there is no question " + question + ", only " + known);
            }
            if (answer.isBlank()) {
                throw new IllegalArgumentException(question + " needs an answer");
            }
        });
        @SuppressWarnings("unchecked")
        Map<String, Object> merged = new TreeMap<>(Yaml.read(artifact("answers"), Map.class));
        merged.putAll(answers);
        setInput("answers", Yaml.write(merged), human(person));
    }

    public void amendRequest(String request, String person) {
        requireActive();
        setInput("request", request, human(person));
    }

    /** Works without the lock, so it can reach a run that is busy. */
    public static void requestStop(Path directory) {
        try {
            Files.writeString(directory.resolve("STOP"), "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean consumeStopRequest() {
        try {
            return Files.deleteIfExists(directory.resolve("STOP"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String human(String person) {
        if (person == null || !person.matches("[\\p{L}\\p{N} ._@-]{2,60}")) {
            throw new IllegalArgumentException("say who decides, for example --by sai");
        }
        return "human:" + person;
    }

    private void requireActive() {
        if (state.status() == RunState.Status.COMPLETED || state.status() == RunState.Status.FAILED) {
            throw new IllegalStateException("run " + id + " has ended");
        }
    }

    private Stage requireWaiting(String stageId, StageStatus expected) {
        requireActive();
        Stage stage = state.stages().get(stageId);
        if (stage == null || stage.status() != expected) {
            throw new IllegalStateException(stageId + " is not waiting for approval");
        }
        return stage;
    }

    // ---- content ----

    public String store(String content) {
        String key = Hash.of(content);
        Path file = directory.resolve("objects").resolve(key);
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, content);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return key;
    }

    public String load(String key) {
        try {
            String content = Files.readString(directory.resolve("objects").resolve(key));
            if (!Hash.of(content).equals(key)) {
                throw new IllegalStateException("stored object " + Hash.brief(key) + " was changed");
            }
            return content;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The current version of an artifact, or null. */
    public String artifact(String name) {
        String key = state.artifacts().get(name);
        return key == null ? null : load(key);
    }

    public StageResult stageResult(String stageId) {
        String key = state.stage(stageId).result();
        if (key == null) {
            throw new IllegalStateException(stageId + " has no result yet");
        }
        return Yaml.fromJson(load(key), StageResult.class);
    }

    // ---- structure ----

    public StageGraph graph() {
        String plan = artifact("plan");
        return plan == null ? template : template.expand(Yaml.read(plan, Plan.class));
    }

    public Plan.Task task(String stageId) {
        return Yaml.read(artifact("plan"), Plan.class).tasks().stream()
                .filter(task -> task.stageId().equals(stageId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no task for " + stageId));
    }

    /** File layers in graph order, so the result does not depend on which lane finished first. */
    public Map<String, ChangeSet> layers() {
        Map<String, ChangeSet> layers = new LinkedHashMap<>();
        for (StageDef stage : graph().inOrder()) {
            String key = state.stage(stage.id()).changes();
            if (key != null) {
                layers.put(stage.id(), Yaml.fromJson(load(key), ChangeSet.class));
            }
        }
        return layers;
    }

    /** What a stage reads. The values are hashed to decide whether finished work is still current. */
    public Map<String, String> inputsOf(StageDef stage) {
        Map<String, String> inputs = new TreeMap<>();
        for (String name : stage.inputs()) {
            String value = switch (name) {
                case "baseline" -> workspace.baselineHash();
                case "tree" -> workspace.hash();
                case "source-tree" -> workspace.sourceHash();
                case "task" -> Yaml.write(task(stage.id()));
                case "base-files" -> filesBelow(stage);
                default -> artifact(name);
            };
            if (value != null) {
                inputs.put(name, value);
            }
        }
        return inputs;
    }

    /**
     * The version of each file that this task builds on. If an earlier task changes one of them,
     * this task is out of date even though its own instructions are the same.
     */
    private String filesBelow(StageDef stage) {
        Map<String, String> below = new TreeMap<>();
        List<String> paths = task(stage.id()).paths();
        var ancestors = graph().ancestorsOf(stage.id());
        for (String path : workspace.baselineFiles()) {
            if (Policy.matchesAny(paths, path)) {
                below.put(path, Hash.of(workspace.baselineFile(path)));
            }
        }
        layers().forEach((owner, layer) -> layer.files().forEach((path, content) -> {
            if (ancestors.contains(owner) && Policy.matchesAny(paths, path)) {
                below.put(path, Hash.of(content));
            }
        }));
        return Yaml.json(below);
    }

    public static Map<String, String> hashAll(Map<String, String> inputs) {
        Map<String, String> hashes = new TreeMap<>();
        inputs.forEach((name, value) -> hashes.put(name, Hash.of(value)));
        return hashes;
    }

    public List<String> waiting() {
        List<String> waiting = new ArrayList<>();
        state.stages().forEach((stage, current) -> {
            if (current.status() == StageStatus.AWAITING_ANSWERS || current.status() == StageStatus.AWAITING_APPROVAL) {
                waiting.add(stage);
            }
        });
        return waiting;
    }

    public String id() {
        return id;
    }

    public Path directory() {
        return directory;
    }

    public EventLog log() {
        return log;
    }

    public RunState state() {
        return state;
    }

    public Workspace workspace() {
        return workspace;
    }

    public Policy policy() {
        return policy;
    }

    public Clock clock() {
        return clock;
    }

    @Override
    public void close() {
        try {
            lockFile.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
