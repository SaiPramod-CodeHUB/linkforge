package dev.linkforge.orchestrator.cli;

import dev.linkforge.orchestrator.engine.Engine;
import dev.linkforge.orchestrator.engine.Workers;
import dev.linkforge.orchestrator.model.Hash;
import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.report.Metrics;
import dev.linkforge.orchestrator.report.Narrator;
import dev.linkforge.orchestrator.report.RunReport;
import dev.linkforge.orchestrator.run.Event;
import dev.linkforge.orchestrator.run.EventLog;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.run.RunState;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import dev.linkforge.orchestrator.run.Workspace;
import dev.linkforge.orchestrator.worker.ClaudeAgent;
import dev.linkforge.orchestrator.worker.FaultyWorker;
import dev.linkforge.orchestrator.worker.RecordedAgent;
import dev.linkforge.orchestrator.worker.Worker;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(name = "linkforge", mixinStandardHelpOptions = true, version = "linkforge 1.0.0",
        description = "Turns a requirement into reviewed, tested and approved code.")
public final class Main {

    private static final int EXIT_WAITING = 3;

    static final class Home {
        @Option(names = "--home", description = "Project directory (default: LINKFORGE_HOME or the current one)")
        private Path home;

        @Option(names = "--runs", description = "Where runs are kept (default: runs in the project directory)")
        private Path runs;

        Path path(String name) {
            String fromEnvironment = System.getenv("LINKFORGE_HOME");
            Path root = home != null ? home : Path.of(fromEnvironment == null ? "." : fromEnvironment);
            return root.toAbsolutePath().normalize().resolve(name);
        }

        Path runs() {
            return runs != null ? runs.toAbsolutePath().normalize() : path("runs");
        }

        Run open(String id) {
            return Run.open(runs().resolve(id), Clock.systemUTC());
        }
    }

    public static void main(String[] args) {
        CommandLine cli = new CommandLine(new Main());
        cli.setExecutionExceptionHandler((error, command, parsed) -> {
            boolean expected = error instanceof IllegalArgumentException || error instanceof IllegalStateException;
            command.getErr().println(expected ? "error: " + error.getMessage() : stackTrace(error));
            return 1;
        });
        System.exit(cli.execute(args));
    }

    private static String stackTrace(Exception error) {
        StringWriter text = new StringWriter();
        error.printStackTrace(new PrintWriter(text));
        return text.toString();
    }

    // ---- moving runs forward ----

    @Command(description = "Start a run and work until a person is needed.")
    int run(
            @Mixin Home home,
            @Parameters(arity = "0..1", description = "greenfield, brownfield or ambiguous") String scenario,
            @Option(names = "--request", description = "Your own requirement as a text file. Needs --agent claude")
            Path request,
            @Option(names = "--base", description = "Code to start from") Path base,
            @Option(names = "--agent", defaultValue = "recorded", description = "recorded or claude") String agent,
            @Option(names = "--fault", description = "Break an agent on purpose, e.g. docs=error*3") List<String> faults)
            throws IOException {
        if ((scenario == null) == (request == null)) {
            throw new IllegalArgumentException("give a scenario or --request, not both");
        }
        if (request != null && agent.equals("recorded")) {
            throw new IllegalArgumentException("the recorded agent only knows the scenarios, so add --agent claude");
        }
        String name = scenario == null ? "custom" : scenario;
        String text = Files.readString(request != null ? request : playbook(home, name).resolve("request.md"));
        Path start = base != null || scenario == null ? base : baseOf(home, name);
        try (Run run = Run.create(home.runs(), name, text, start, home.path("config"), agent, Clock.systemUTC())) {
            return advance(home, run, faults);
        }
    }

    @Command(description = "Continue a run after a pause, a stop or a crash.")
    int resume(@Mixin Home home, @Parameters String id, @Option(names = "--fault") List<String> faults) {
        try (Run run = home.open(id)) {
            return advance(home, run, faults);
        }
    }

    @Command(description = "Play scenarios with scripted people. Default: all three, each building on the last.")
    int demo(
            @Mixin Home home,
            @Parameters(arity = "0..*") List<String> scenarios,
            @Option(names = "--fault") List<String> faults,
            @Option(names = "--expect", description = "Fail unless the last result equals this directory") Path expect)
            throws IOException {
        Run last = null;
        for (String name : scenarios == null ? List.of("greenfield", "brownfield", "ambiguous") : scenarios) {
            Path playbook = playbook(home, name);
            Demo.Scenario scenario = Demo.Scenario.parse(Files.readString(playbook.resolve("scenario.yaml")));
            System.out.println("\n=== " + name + ": " + scenario.title());
            try (Run run = Run.create(home.runs(), name, Files.readString(playbook.resolve("request.md")),
                    baseOf(home, name), home.path("config"), "recorded", Clock.systemUTC())) {
                int[] printed = {0};
                RunState.Status status = Demo.play(run, workers(home, run, faults), scenario, current -> {
                    List<Event> events = current.log().all();
                    events.subList(printed[0], events.size()).forEach(event -> System.out.println(Narrator.line(event)));
                    printed[0] = events.size();
                });
                writeReports(run);
                System.out.println("=== " + run.id() + " " + status.name().toLowerCase() + ", see "
                        + home.runs().relativize(run.directory().resolve("timeline.html")) + " in the runs directory");
                if (status != RunState.Status.COMPLETED) {
                    return 1;
                }
                last = run;
            }
        }
        return expect == null || last == null ? 0 : compare(last.workspace().root(), expect);
    }

    @Command(description = "Ask a busy run to stop after the work in progress. It can be resumed.")
    void stop(@Mixin Home home, @Parameters String id) {
        Run.requestStop(home.runs().resolve(id));
        System.out.println(id + " will stop when its current stages finish");
    }

    // ---- people decide ----

    @Command(description = "Approve what a stage is waiting for.")
    void approve(
            @Mixin Home home, @Parameters String id, @Parameters String stage,
            @Option(names = "--by", required = true) String person, @Option(names = "--note") String note) {
        try (Run run = home.open(id)) {
            run.approve(stage, person, note);
            System.out.println("approved. Continue with: ./linkforge resume " + id);
        }
    }

    @Command(description = "Send work back with a reason.")
    void reject(
            @Mixin Home home, @Parameters String id, @Parameters String stage,
            @Option(names = "--by", required = true) String person,
            @Option(names = "--reason", required = true) String reason) {
        try (Run run = home.open(id)) {
            run.reject(stage, person, reason);
            System.out.println("sent back. Continue with: ./linkforge resume " + id);
        }
    }

    @Command(description = "Answer questions, or change an earlier answer: answer RUN Q1=... Q2=...")
    void answer(
            @Mixin Home home, @Parameters String id, @Parameters(arity = "1..*") Map<String, String> answers,
            @Option(names = "--by", required = true) String person) {
        try (Run run = home.open(id)) {
            run.answer(answers, person);
            System.out.println("recorded. Continue with: ./linkforge resume " + id);
        }
    }

    @Command(description = "Replace the requirement of a run in progress.")
    void amend(
            @Mixin Home home, @Parameters String id, @Option(names = "--request", required = true) Path request,
            @Option(names = "--by", required = true) String person) throws IOException {
        try (Run run = home.open(id)) {
            run.amendRequest(Files.readString(request), person);
            System.out.println("recorded. Continue with: ./linkforge resume " + id);
        }
    }

    // ---- looking ----

    @Command(description = "Show where a run is and what it needs.")
    void status(@Mixin Home home, @Parameters String id) {
        try (Run run = home.open(id)) {
            printStatus(run);
        }
    }

    @Command(description = "Show the work that a stage produced, for review before approval.")
    void show(@Mixin Home home, @Parameters String id, @Parameters String stage) {
        try (Run run = home.open(id)) {
            StageResult result = run.stageResult(stage);
            result.artifacts().forEach((name, content) ->
                    System.out.println("--- " + name + "\n" + content.stripTrailing() + "\n"));
            result.changes().files().forEach((path, content) ->
                    System.out.println("--- file " + path + "\n" + content.stripTrailing() + "\n"));
            result.decisions().forEach(decision -> System.out.println("decision: " + decision.choice()
                    + "\n  because " + decision.because() + "\n  instead of " + decision.insteadOf()));
        }
    }

    @Command(description = "Print the event log in plain words.")
    void log(@Mixin Home home, @Parameters String id) {
        new EventLog(home.runs().resolve(id).resolve("events.jsonl"), Clock.systemUTC())
                .all().forEach(event -> System.out.println(Narrator.line(event)));
    }

    @Command(description = "Trace a file back to the task, the criteria and the people behind it.")
    void why(@Mixin Home home, @Parameters String id, @Parameters String path) {
        try (Run run = home.open(id)) {
            List<String> owners = run.layers().entrySet().stream()
                    .filter(layer -> layer.getValue().files().containsKey(path)).map(Map.Entry::getKey).toList();
            if (owners.isEmpty()) {
                throw new IllegalArgumentException("this run did not change " + path);
            }
            Spec spec = Yaml.read(run.artifact("spec"), Spec.class);
            for (String owner : owners) {
                System.out.println(path + "\n  written by   " + owner);
                if (owner.startsWith("build:")) {
                    var task = run.task(owner);
                    System.out.println("  for task     " + task.title());
                    spec.acceptanceCriteria().stream().filter(c -> task.criteria().contains(c.id()))
                            .forEach(c -> System.out.println("  to satisfy   " + c.id() + " " + c.text()));
                }
                run.state().stage(owner).inputs().forEach((name, hash) ->
                        System.out.println("  made from    " + name + " " + Hash.brief(hash)));
                run.stageResult(owner).decisions().forEach(decision ->
                        System.out.println("  decided      " + decision.choice() + ", because " + decision.because()));
                List<String> chain = new ArrayList<>(run.graph().ancestorsOf(owner));
                chain.add(owner);
                run.log().all().stream()
                        .filter(event -> event.type() == Event.Type.APPROVAL_GRANTED && chain.contains(event.stage())
                                && event.text("subject").equals(run.state().stage(event.stage()).subject()))
                        .forEach(event -> System.out.println("  approved     " + event.stage() + " by " + event.actor()
                                + " at " + event.at()));
            }
        }
    }

    @Command(description = "Write report.md and timeline.html into the run directory.")
    void report(@Mixin Home home, @Parameters String id) throws IOException {
        try (Run run = home.open(id)) {
            writeReports(run);
            System.out.println("wrote " + run.directory().resolve("report.md") + " and timeline.html");
        }
    }

    @Command(description = "Reliability figures over all runs.")
    void metrics(@Mixin Home home) throws IOException {
        Map<String, Metrics> all = new TreeMap<>();
        for (Path directory : runDirectories(home)) {
            all.put(directory.getFileName().toString(),
                    Metrics.of(new EventLog(directory.resolve("events.jsonl"), Clock.systemUTC()).all()));
        }
        System.out.print(all.isEmpty() ? "no runs yet\n" : Metrics.table(all));
    }

    @Command(description = "Check that no event log was changed after it was written.")
    int audit(@Mixin Home home) throws IOException {
        int broken = 0;
        for (Path directory : runDirectories(home)) {
            Optional<String> problem =
                    new EventLog(directory.resolve("events.jsonl"), Clock.systemUTC()).findTampering();
            System.out.println(directory.getFileName() + ": " + problem.orElse("intact"));
            broken += problem.isPresent() ? 1 : 0;
        }
        return broken == 0 ? 0 : 1;
    }

    @Command(description = "Copy the released code out of a completed run. Only a person does this.")
    void promote(@Mixin Home home, @Parameters String id, @Option(names = "--to", required = true) Path target)
            throws IOException {
        try (Run run = home.open(id)) {
            if (run.state().status() != RunState.Status.COMPLETED) {
                throw new IllegalStateException(id + " has no approved release");
            }
            Workspace.copy(run.workspace().root(), target);
            System.out.println("copied the release of " + id + " to " + target);
        }
    }

    // ---- helpers ----

    private static int advance(Home home, Run run, List<String> faults) {
        int before = run.log().all().size();
        RunState.Status status = new Engine(run, workers(home, run, faults)).advance();
        List<Event> events = run.log().all();
        events.subList(Math.min(before, events.size()), events.size())
                .forEach(event -> System.out.println(Narrator.line(event)));
        System.out.println();
        printStatus(run);
        return switch (status) {
            case COMPLETED -> 0;
            case PAUSED, STOPPED -> EXIT_WAITING;
            default -> 1;
        };
    }

    private static void printStatus(Run run) {
        System.out.println(run.id() + ": " + run.state().status().name().toLowerCase());
        for (StageDef stage : run.graph().inOrder()) {
            StageStatus status = run.state().stage(stage.id()).status();
            System.out.printf("  %-13s %s%n", stage.id(), status.name().toLowerCase().replace('_', ' '));
        }
        for (String stage : run.waiting()) {
            if (run.state().stage(stage).status() == StageStatus.AWAITING_ANSWERS) {
                Yaml.read(run.stageResult(stage).artifacts().get("spec"), Spec.class).openQuestions()
                        .forEach(question -> System.out.println("\n" + question.id() + ": " + question.question()
                                + "\n  why it matters: " + question.whyItMatters()
                                + "\n  options:        " + String.join(" | ", question.options())
                                + "\n  recommended:    " + question.recommended()));
                System.out.println("\n./linkforge answer " + run.id() + " Q1=... --by you");
            } else {
                System.out.println("\n./linkforge show " + run.id() + " " + stage
                        + "\n./linkforge approve " + run.id() + " " + stage + " --by you"
                        + "\n./linkforge reject " + run.id() + " " + stage + " --by you --reason \"...\"");
            }
        }
    }

    private static Workers workers(Home home, Run run, List<String> faults) {
        Worker agent;
        Worker fallback;
        switch (run.state().agent()) {
            case "recorded" -> {
                agent = new RecordedAgent("recorded-agent", home.path("playbooks"));
                fallback = new RecordedAgent("recorded-fallback", home.path("playbooks"));
            }
            case "claude" -> {
                agent = claude(home, "LINKFORGE_MODEL", "claude-opus-5-5");
                fallback = claude(home, "LINKFORGE_FALLBACK_MODEL", "claude-sonnet-5-5");
            }
            default -> throw new IllegalArgumentException("the agent is recorded or claude");
        }
        if (faults != null) {
            agent = new FaultyWorker(agent, faults.stream().map(FaultyWorker.Fault::parse).toList());
        }
        return new Workers(run, agent, fallback);
    }

    private static Worker claude(Home home, String variable, String defaultModel) {
        Map<String, String> environment = System.getenv();
        String key = environment.get("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("set ANTHROPIC_API_KEY to use the claude agent");
        }
        return new ClaudeAgent(environment.getOrDefault(variable, defaultModel), key,
                URI.create(environment.getOrDefault("ANTHROPIC_BASE_URL", "https://api.anthropic.com")),
                home.path("config/prompts"));
    }

    private static Path playbook(Home home, String scenario) {
        Path playbook = home.path("playbooks").resolve(scenario);
        if (!scenario.matches("\\w+") || !Files.isDirectory(playbook)) {
            throw new IllegalArgumentException("no scenario called " + scenario);
        }
        return playbook;
    }

    /** Brownfield work starts from the newest release of the scenario before it. */
    private static Path baseOf(Home home, String scenario) throws IOException {
        String base = Demo.Scenario.parse(
                Files.readString(playbook(home, scenario).resolve("scenario.yaml"))).base();
        if (base == null) {
            return null;
        }
        return runDirectories(home).stream()
                .filter(directory -> directory.getFileName().toString().matches(base + "-\\d+"))
                .filter(directory -> new EventLog(directory.resolve("events.jsonl"), Clock.systemUTC())
                        .all().getLast().type() == Event.Type.RUN_COMPLETED)
                .max(Comparator.comparingInt(directory -> Integer.parseInt(
                        directory.getFileName().toString().substring(base.length() + 1))))
                .map(directory -> directory.resolve("workspace"))
                .orElseThrow(() -> new IllegalStateException(
                        scenario + " builds on " + base + ", so first run: ./linkforge demo " + base));
    }

    private static List<Path> runDirectories(Home home) throws IOException {
        if (!Files.isDirectory(home.runs())) {
            return List.of();
        }
        try (Stream<Path> directories = Files.list(home.runs())) {
            return directories.filter(path -> Files.exists(path.resolve("events.jsonl"))).sorted().toList();
        }
    }

    private static void writeReports(Run run) throws IOException {
        RunReport report = new RunReport(run);
        Files.writeString(run.directory().resolve("report.md"), report.markdown());
        Files.writeString(run.directory().resolve("timeline.html"), report.html());
    }

    private static int compare(Path actual, Path expected) throws IOException {
        Map<String, String> left = contents(actual);
        Map<String, String> right = contents(expected);
        List<String> different = Stream.concat(left.keySet().stream(), right.keySet().stream()).distinct().sorted()
                .filter(path -> !Objects.equals(left.get(path), right.get(path))).toList();
        System.out.println(different.isEmpty() ? "\nThe result is identical to " + expected
                : "\nThe result differs from " + expected + " in " + different);
        return different.isEmpty() ? 0 : 1;
    }

    private static Map<String, String> contents(Path directory) throws IOException {
        Path copy = Files.createTempDirectory("linkforge-compare");
        Workspace.copy(directory, copy);
        Map<String, String> contents = new TreeMap<>();
        try (Stream<Path> files = Files.walk(copy).sorted(Comparator.reverseOrder())) {
            for (Path file : files.toList()) {
                if (Files.isRegularFile(file)) {
                    contents.put(copy.relativize(file).toString().replace('\\', '/'), Files.readString(file));
                }
                Files.delete(file);
            }
        }
        return contents;
    }
}
