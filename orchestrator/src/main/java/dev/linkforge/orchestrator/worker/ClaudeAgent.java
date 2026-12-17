package dev.linkforge.orchestrator.worker;

import com.fasterxml.jackson.databind.JsonNode;
import dev.linkforge.orchestrator.model.ChangeSet;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Asks a Claude model to do the work of a stage. The model only returns text: it has no tools and
 * no access to the workspace, so everything it proposes goes through the gates like any other work.
 */
public final class ClaudeAgent implements Worker {

    private static final int MAX_OUTPUT_TOKENS = 32_000;
    private static final int MAX_FILE_CHARACTERS = 400_000;

    private final String model;
    private final String apiKey;
    private final URI endpoint;
    private final Path prompts;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

    public ClaudeAgent(String model, String apiKey, URI baseUrl, Path prompts) {
        this.model = model;
        this.apiKey = apiKey;
        this.endpoint = baseUrl.resolve("/v1/messages");
        this.prompts = prompts;
    }

    @Override
    public String name() {
        return model;
    }

    @Override
    public StageResult perform(Request request) throws WorkerException, InterruptedException {
        try {
            String system = Files.readString(prompts.resolve("common.md")) + "\n"
                    + Files.readString(prompts.resolve(request.stage().family() + ".md"));
            String body = Yaml.json(Map.of(
                    "model", model,
                    "max_tokens", MAX_OUTPUT_TOKENS,
                    "system", system,
                    "messages", List.of(Map.of("role", "user", "content", describe(request)))));
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofMinutes(9))
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new WorkerException("the model API answered " + response.statusCode());
            }
            return parse(response.body());
        } catch (IOException e) {
            throw new WorkerException("the model API could not be reached: " + e.getMessage(), e);
        }
    }

    private static String describe(Request request) {
        StringBuilder text = new StringBuilder("Stage: ").append(request.stage().id()).append('\n');
        text.append("Required artifacts: ").append(request.stage().outputs()).append("\n\n");
        request.inputs().forEach((name, value) -> section(text, "input " + name, value));
        if (!request.feedback().isEmpty()) {
            section(text, "feedback on your earlier versions", String.join("\n", request.feedback()));
        }
        int budget = MAX_FILE_CHARACTERS;
        for (Map.Entry<String, String> file : request.files().entrySet()) {
            budget -= file.getValue().length();
            if (budget < 0) {
                section(text, "note", "more files exist but were left out for size");
                break;
            }
            section(text, "file " + file.getKey(), file.getValue());
        }
        return text.toString();
    }

    private static void section(StringBuilder text, String title, String content) {
        text.append("=== ").append(title).append(" ===\n").append(content.stripTrailing()).append("\n\n");
    }

    private static StageResult parse(String body) throws WorkerException {
        try {
            JsonNode message = Yaml.fromJson(body, JsonNode.class);
            if (!"end_turn".equals(message.path("stop_reason").asText())) {
                throw new WorkerException("the model stopped early: " + message.path("stop_reason").asText());
            }
            StringBuilder text = new StringBuilder();
            message.path("content").forEach(block -> text.append(block.path("text").asText("")));
            int start = text.indexOf("{");
            int end = text.lastIndexOf("}");
            if (start < 0 || end < start) {
                throw new WorkerException("the model did not return a JSON object");
            }
            Work work = Yaml.fromJson(text.substring(start, end + 1), Work.class);
            long tokens = message.path("usage").path("input_tokens").asLong()
                    + message.path("usage").path("output_tokens").asLong();
            return new StageResult(work.artifacts(), ChangeSet.of(
                    work.files() == null ? Map.of() : work.files()), work.decisions(), tokens);
        } catch (Yaml.InvalidDocumentException e) {
            throw new WorkerException("the model returned unusable output: " + e.getMessage(), e);
        }
    }

    /** The answer format that prompts/common.md describes. */
    private record Work(
            Map<String, String> artifacts, Map<String, String> files, List<StageResult.Decision> decisions) {
    }
}
