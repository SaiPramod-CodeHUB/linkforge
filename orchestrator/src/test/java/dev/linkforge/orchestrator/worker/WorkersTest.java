package dev.linkforge.orchestrator.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.worker.ImpactAnalyzer.Impact;
import dev.linkforge.orchestrator.worker.Worker.Request;
import dev.linkforge.orchestrator.worker.Worker.WorkerException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkersTest {

    private static Request request(int revision, Map<String, String> inputs, List<String> feedback) {
        StageDef stage = new StageDef("build:T1", "agent", null, null, null, null, null, null, false, false);
        return new Request("demo", stage, revision, inputs, feedback, Map.of("src/main/A.java", "class A { }"));
    }

    @Nested
    class Recorded {

        @Test
        void playsTheLatestDraftThatIsNotNewerThanTheRevisionAndFillsParameters(@TempDir Path playbooks)
                throws Exception {
            for (String draft : List.of("r1", "r3")) {
                Path files = Files.createDirectories(playbooks.resolve("demo/stages/build-T1/" + draft + "/files/src"));
                Files.writeString(files.resolve("A.java"), draft + " @@limit@@ @@other:none@@");
            }
            RecordedAgent agent = new RecordedAgent("recorded", playbooks);
            Map<String, String> inputs = Map.of("task", "parameters: { limit: \"9\" }");

            assertThat(contentOf(agent.perform(request(2, inputs, List.of())))).isEqualTo("r1 9 none");
            assertThat(contentOf(agent.perform(request(4, inputs, List.of())))).isEqualTo("r3 9 none");
            assertThatThrownBy(() -> agent.perform(request(1, Map.of(), List.of())))
                    .isInstanceOf(WorkerException.class).hasMessageContaining("limit");
        }

        private static String contentOf(StageResult result) {
            return result.changes().files().get("src/A.java");
        }
    }

    @Nested
    class Claude {

        private final AtomicReference<String> sent = new AtomicReference<>();

        @Test
        void sendsInputsAndFeedbackAndReadsTheProposal() throws Exception {
            StageResult result = ask(200, reply("end_turn", """
                    Here it is: {"files": {"src/main/A.java": "class A { int x; }"},
                     "decisions": [{"choice": "c", "because": "b", "insteadOf": "i"}]}"""));

            assertThat(result.changes().files()).containsEntry("src/main/A.java", "class A { int x; }");
            assertThat(result.decisions()).hasSize(1);
            assertThat(result.tokens()).isEqualTo(30);
            JsonNode body = Yaml.fromJson(sent.get(), JsonNode.class);
            assertThat(body.path("model").asText()).isEqualTo("test-model");
            assertThat(body.path("messages").path(0).path("content").asText())
                    .contains("class A { }", "BF-3 failed", "the task text");
        }

        @Test
        void unusableAnswersAreErrorsThatCanBeRetried() {
            assertThatThrownBy(() -> ask(529, "{}")).isInstanceOf(WorkerException.class).hasMessageContaining("529");
            assertThatThrownBy(() -> ask(200, reply("max_tokens", "{\"files\": {"))).hasMessageContaining("stopped early");
            assertThatThrownBy(() -> ask(200, reply("end_turn", "I cannot do that"))).hasMessageContaining("JSON");
        }

        private StageResult ask(int status, String answer) throws Exception {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/v1/messages", exchange -> {
                sent.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] body = answer.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            try {
                URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
                return new ClaudeAgent("test-model", "key", url, Path.of("../config/prompts"))
                        .perform(request(2, Map.of("task", "the task text"), List.of("BF-3 failed")));
            } finally {
                server.stop(0);
            }
        }

        private static String reply(String stopReason, String text) {
            return Yaml.json(Map.of("stop_reason", stopReason,
                    "content", List.of(Map.of("type", "text", "text", text)),
                    "usage", Map.of("input_tokens", 10, "output_tokens", 20)));
        }
    }

    @Test
    void impactFollowsUsersOfATypeButNotWhatItUsesOrMentionsInComments() {
        Impact impact = ImpactAnalyzer.analyze(List.of("Store", "Missing"), Map.of(
                "src/main/java/a/Store.java", "class Store { Base base; String q = \"SELECT x FROM links\"; }",
                "src/main/java/a/Base.java", "class Base { }",
                "src/main/java/a/Service.java", "class Service { Store store; }",
                "src/main/java/a/Api.java",
                "@RequestMapping(\"/api\") class Api { Service s; @GetMapping(\"/x\") void x() { } @PostMapping void y() { } }",
                "src/main/java/a/Other.java", "/* like Store */ class Other { }",
                "src/test/java/a/ServiceTest.java", "class ServiceTest { Service s; }"));

        assertThat(impact.affected()).extracting(ImpactAnalyzer.Affected::type)
                .containsExactly("Store", "Service", "Api");
        assertThat(impact.endpoints()).containsExactly("GET /api/x", "POST /api");
        assertThat(impact.tables()).containsExactly("links");
        assertThat(impact.tests()).containsExactly("src/test/java/a/ServiceTest.java");
        assertThat(impact.unknownSeeds()).containsExactly("Missing");
    }

    @Test
    void findsTheCriteriaOfEachTestMethod() {
        assertThat(Verifier.tagsIn("""
                @Test
                @Tag("X-1")
                @Tag("X-2")
                void first() throws Exception { }

                @ParameterizedTest
                @Tag("X-3")
                @ValueSource(strings = {"a(b)", "c\\"d"})
                void second(String value) { }

                @Test
                void untagged() { }
                """)).isEqualTo(Map.of("first", List.of("X-1", "X-2"), "second", List.of("X-3")));
    }

    @Test
    void aFaultDescriptionIsParsedOrRefused() {
        assertThat(FaultyWorker.Fault.parse("build:T4=stubborn").times()).isEqualTo(Integer.MAX_VALUE);
        assertThat(FaultyWorker.Fault.parse("design=error*2").times()).isEqualTo(2);
        assertThatThrownBy(() -> FaultyWorker.Fault.parse("design=explode")).hasMessageContaining("looks like");
    }
}
