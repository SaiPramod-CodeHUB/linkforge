package dev.linkforge.orchestrator.worker;

import com.fasterxml.jackson.databind.JsonNode;
import dev.linkforge.orchestrator.model.ChangeSet;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.StageResult.Decision;
import dev.linkforge.orchestrator.model.Yaml;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Plays back agent output that was written beforehand, so a demo needs no network and gives the
 * same result each time. Only the authoring is recorded. Gates, approvals, commits, builds and
 * tests run for real, and a recorded draft can fail them.
 *
 * <p>Drafts live in playbooks/{scenario}/stages/{stage}/r{revision}. Placeholders such as
 * {@code @@limit@@} are filled from the parameters in the stage's inputs.
 */
public final class RecordedAgent implements Worker {

    private static final Pattern PLACEHOLDER = Pattern.compile("@@([\\w.]+?)(?::([^@]*))?@@");

    private final String name;
    private final Path playbooks;

    public RecordedAgent(String name, Path playbooks) {
        this.name = name;
        this.playbooks = playbooks;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public StageResult perform(Request request) throws WorkerException {
        Path drafts = playbooks.resolve(request.scenario()).resolve("stages")
                .resolve(request.stage().id().replace(':', '-'));
        Path draft = null;
        for (int revision = 1; revision <= request.revision(); revision++) {
            Path candidate = drafts.resolve("r" + revision);
            draft = Files.isDirectory(candidate) ? candidate : draft;
        }
        if (draft == null) {
            throw new WorkerException("no recording for " + request.stage().id() + " in " + request.scenario());
        }
        Map<String, String> parameters = parameters(request.inputs());
        Path decisions = draft.resolve("decisions.yaml");
        try {
            return new StageResult(
                    read(draft.resolve("artifacts"), parameters),
                    ChangeSet.of(read(draft.resolve("files"), parameters)),
                    Files.exists(decisions)
                            ? Arrays.asList(Yaml.read(fill(Files.readString(decisions), parameters), Decision[].class))
                            : List.of(),
                    0);
        } catch (IOException e) {
            throw new WorkerException("cannot read " + draft, e);
        }
    }

    private static Map<String, String> read(Path directory, Map<String, String> parameters)
            throws IOException, WorkerException {
        Map<String, String> contents = new TreeMap<>();
        if (Files.isDirectory(directory)) {
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String path = directory.relativize(file).toString().replace('\\', '/');
                    String name = directory.endsWith("artifacts") ? path.replaceAll("\\.\\w+$", "") : path;
                    contents.put(name, fill(Files.readString(file), parameters));
                }
            }
        }
        return contents;
    }

    private static Map<String, String> parameters(Map<String, String> inputs) {
        Map<String, String> parameters = new TreeMap<>();
        for (String source : List.of("spec", "task")) {
            if (inputs.containsKey(source)) {
                Yaml.read(inputs.get(source), JsonNode.class).path("parameters").properties()
                        .forEach(entry -> parameters.put(entry.getKey(), entry.getValue().asText()));
            }
        }
        if (inputs.containsKey("answers")) {
            Yaml.read(inputs.get("answers"), JsonNode.class).properties()
                    .forEach(entry -> parameters.put("answer." + entry.getKey(), entry.getValue().asText()));
        }
        return parameters;
    }

    private static String fill(String text, Map<String, String> parameters) throws WorkerException {
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuilder filled = new StringBuilder();
        while (matcher.find()) {
            String value = parameters.getOrDefault(matcher.group(1), matcher.group(2));
            if (value == null) {
                throw new WorkerException("the recording needs a value for " + matcher.group(1));
            }
            matcher.appendReplacement(filled, Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(filled).toString();
    }
}
