package dev.linkforge.orchestrator.engine;

import static dev.linkforge.orchestrator.engine.TestRun.artifact;
import static dev.linkforge.orchestrator.engine.TestRun.file;
import static dev.linkforge.orchestrator.engine.TestRun.verification;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.run.Event;
import dev.linkforge.orchestrator.run.Event.Type;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import dev.linkforge.orchestrator.run.RunState.Status;
import dev.linkforge.orchestrator.worker.RecordedAgent;
import dev.linkforge.orchestrator.worker.Worker.WorkerException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EngineTest {

    @TempDir
    private Path home;

    @Nested
    class Flow {

        @Test
        void deliversWorkOnlyAfterEveryCheckpoint() throws IOException {
            try (TestRun test = new TestRun(home)) {
                assertThat(test.engine().advance()).isEqualTo(Status.PAUSED);
                assertThat(test.run.waiting()).containsExactly("requirements");
                assertThat(test.callsTo("design")).isZero();

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);

                assertThat(test.fileNow("src/main/C.java")).isNotNull();
                assertThat(test.run.log().all().stream().filter(event -> event.type() == Type.APPROVAL_GRANTED)
                        .map(Event::stage)).containsExactly("requirements", "plan", "release");
            }
        }

        @Test
        void independentTasksRunTogetherAndTheJoinWaits() throws IOException {
            try (TestRun test = new TestRun(home)) {
                CyclicBarrier bothRunning = new CyclicBarrier(2);
                for (String task : List.of("A", "B")) {
                    var normal = test.agent.get("build:" + task);
                    test.agent.put("build:" + task, request -> {
                        try {
                            bothRunning.await(5, TimeUnit.SECONDS);
                        } catch (BrokenBarrierException | TimeoutException e) {
                            throw new WorkerException("the other task was not running");
                        }
                        return normal.perform(request);
                    });
                }

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);

                assertThat(test.count(Type.ATTEMPT_FAILED)).isZero();
                var cSaw = test.calls.stream().filter(call -> call.stage().id().equals("build:C")).findFirst();
                assertThat(cSaw.orElseThrow().files()).containsKeys("src/main/A.java", "src/main/B.java");
            }
        }

        @Test
        void aStoppedRunContinuesWhereItWas() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.advanceTo("plan");
                Run.requestStop(test.run.directory());
                test.run.approve("plan", "tester", null);
                assertThat(test.engine().advance()).isEqualTo(Status.STOPPED);
                assertThat(test.callsTo("build:A")).isZero();

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.callsTo("design")).isEqualTo(1);
            }
        }

        @Test
        void aCrashedRunRepeatsOnlyTheInterruptedStage() throws IOException {
            TestRun crashed = new TestRun(home);
            crashed.advanceTo("plan");
            crashed.run.approve("plan", "tester", null);
            // What the log looks like when the process dies while a stage is running.
            crashed.run.record(Type.STAGE_STARTED, "docs", "engine", Map.of(
                    "worker", "agent", "fingerprint", "f", "inputs", Map.of(), "attempt", 1, "revision", 1));
            crashed.close();

            try (Run reopened = Run.open(crashed.run.directory(), Clock.systemUTC())) {
                assertThat(reopened.state().stage("docs").status()).isEqualTo(StageStatus.RUNNING);
                assertThat(reopened.state().stage("design").status()).isEqualTo(StageStatus.SUCCEEDED);
                var workers = new Workers(reopened, new RecordedAgent("a", home), null);
                new Engine(reopened, workers).advance();
                assertThat(reopened.log().all()).anyMatch(event -> event.type() == Type.STAGE_INTERRUPTED
                        && event.stage().equals("docs"));
            }
        }

        @Test
        void aRunCannotBeChangedFromTwoPlaces() throws IOException {
            try (TestRun test = new TestRun(home)) {
                assertThatThrownBy(() -> Run.open(test.run.directory(), Clock.systemUTC()))
                        .hasMessageContaining("in use");
            }
        }
    }

    @Nested
    class Failure {

        @Test
        void anErrorIsRetriedAndIsNotTreatedAsFeedback() throws IOException {
            try (TestRun test = new TestRun(home)) {
                AtomicInteger calls = new AtomicInteger();
                test.agent.put("design", request -> {
                    if (calls.incrementAndGet() < 3) {
                        throw new WorkerException("timeout");
                    }
                    assertThat(request.revision()).isEqualTo(1);
                    return artifact("design", "late but fine");
                });

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.count(Type.ATTEMPT_FAILED)).isEqualTo(2);
                assertThat(test.count(Type.FALLBACK_ENGAGED)).isZero();
            }
        }

        @Test
        void theFallbackTakesOverWhenRetriesRunOut() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.fallback.put("docs", test.agent.remove("docs"));

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.count(Type.ATTEMPT_FAILED)).isEqualTo(3);
                assertThat(test.count(Type.FALLBACK_ENGAGED)).isEqualTo(1);
            }
        }

        @Test
        void whenTheFallbackFailsTooEverythingIsRolledBack() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.agent.remove("build:C");

                assertThat(test.finish()).isEqualTo(Status.FAILED);

                assertThat(test.count(Type.ATTEMPT_FAILED)).isEqualTo(6);
                assertThat(test.run.workspace().changedFiles()).isEmpty();
                assertThat(test.run.log().all().getLast().text("baselineRestored")).isEqualTo("true");
            }
        }

        @Test
        void aStageThatHangsIsCutOff() throws IOException {
            try (TestRun test = new TestRun(home, null, "maxStageSeconds: 600=>maxStageSeconds: 1")) {
                test.fallback.put("design", test.agent.get("design"));
                test.agent.put("design", request -> {
                    Thread.sleep(60_000);
                    return null;
                });

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.run.log().all()).anyMatch(event -> event.type() == Type.ATTEMPT_FAILED
                        && event.list("reasons").contains("no result after 1 seconds"));
            }
        }

        @Test
        void aFailedTestReopensOnlyTheTaskBehindIt() throws IOException {
            try (TestRun test = new TestRun(home)) {
                AtomicInteger builds = new AtomicInteger();
                test.build = request -> builds.incrementAndGet() == 1 ? verification("X-2") : verification();
                test.agent.put("build:B", request -> file("src/main/B.java", "class B { /* " + request.feedback() + " */ }"));

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);

                assertThat(test.callsTo("build:B")).isEqualTo(2);
                assertThat(test.callsTo("build:A")).isEqualTo(1);
                assertThat(test.callsTo("tests")).isEqualTo(1);
                assertThat(test.fileNow("src/main/B.java")).contains("expected 1 but was 2");
                assertThat(test.count(Type.CHANGES_ROLLED_BACK)).isEqualTo(1);
            }
        }

        @Test
        void repairsAreLimitedAndThenTheBaselineIsRestored() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.build = request -> verification("X-1");

                assertThat(test.finish()).isEqualTo(Status.FAILED);

                assertThat(test.count(Type.REPAIR_REQUESTED)).isEqualTo(2);
                assertThat(test.callsTo("verify")).isEqualTo(3);
                assertThat(test.lastFailure()).contains("still fail after 2 repairs");
                assertThat(test.run.workspace().changedFiles()).isEmpty();
            }
        }
    }

    @Nested
    class People {

        @Test
        void aRejectionReachesTheAgentAsFeedback() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.advanceTo("plan");
                test.run.reject("plan", "tester", "split task A");
                test.engine().advance();

                var second = test.calls.getLast();
                assertThat(second.stage().id()).isEqualTo("plan");
                assertThat(second.revision()).isEqualTo(2);
                assertThat(second.feedback()).containsExactly("split task A");
                assertThat(test.callsTo("build:A")).isZero();
            }
        }

        @Test
        void decisionsNeedANameAndRejectionsNeedAReason() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.engine().advance();
                assertThatThrownBy(() -> test.run.approve("requirements", " ", null)).hasMessageContaining("who");
                assertThatThrownBy(() -> test.run.reject("requirements", "sai", "")).hasMessageContaining("reason");
                assertThatThrownBy(() -> test.run.approve("plan", "sai", null)).hasMessageContaining("not waiting");
            }
        }

        @Test
        void openQuestionsPauseTheRunUntilSomeoneAnswers() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.agent.put("requirements", request -> artifact("spec", specAsking(request.inputs().get("answers"))));
                assertThat(test.engine().advance()).isEqualTo(Status.PAUSED);
                assertThat(test.statusOf("requirements")).isEqualTo(StageStatus.AWAITING_ANSWERS);
                assertThatThrownBy(() -> test.run.approve("requirements", "sai", null)).hasMessageContaining("not waiting");
                assertThatThrownBy(() -> test.run.answer(Map.of("Q9", "5"), "sai")).hasMessageContaining("no question Q9");

                test.run.answer(Map.of("Q1", "5"), "sai");

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.fileNow("src/main/A.java")).contains("limit = 5");
            }
        }

        @Test
        void anAgentCannotAnswerItsOwnQuestion() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.agent.put("requirements", request -> artifact("spec", specAsking("{Q1: \"100\"}")));

                assertThat(test.engine().advance()).isEqualTo(Status.FAILED);
                assertThat(test.lastFailure()).contains("Q1 has an answer that no person gave");
            }
        }
    }

    @Nested
    class Replanning {

        /** Regression: a run was once released on an approval given before the answer changed. */
        @Test
        void aLateChangeWithdrawsThePendingReleaseAndRedoesOnlyWhatItAffects() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.agent.put("requirements", request -> artifact("spec", specAsking(request.inputs().get("answers"))));
                test.engine().advance();
                test.run.answer(Map.of("Q1", "5"), "sai");
                test.advanceTo("release");

                test.run.answer(Map.of("Q1", "7"), "sai");
                test.engine().advance();

                assertThat(test.run.waiting()).containsExactly("requirements");
                assertThatThrownBy(() -> test.run.approve("release", "sai", null)).hasMessageContaining("not waiting");
                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.fileNow("src/main/A.java")).contains("limit = 7");
                assertThat(test.callsTo("build:A")).isEqualTo(2);
                assertThat(test.callsTo("build:B")).isEqualTo(1);
                assertThat(test.callsTo("build:C")).isEqualTo(1);
            }
        }

        /** The same, when the release had already been approved but not yet published. */
        @Test
        void anApprovalGivenJustBeforeAChangeDoesNotCount() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.agent.put("requirements", request -> artifact("spec", specAsking(request.inputs().get("answers"))));
                test.engine().advance();
                test.run.answer(Map.of("Q1", "5"), "sai");
                test.advanceTo("release");
                test.run.approve("release", "sai", null);
                test.run.answer(Map.of("Q1", "7"), "sai");

                assertThat(test.engine().advance()).isEqualTo(Status.PAUSED);
                assertThat(test.run.waiting()).containsExactly("requirements");
            }
        }

        @Test
        void redoneWorkThatComesOutTheSameStopsTheReplanAndKeepsItsApproval() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.advanceTo("release");
                test.run.amendRequest("please, with better spelling", "sai");

                test.engine().advance();

                assertThat(test.run.waiting()).containsExactly("release");
                assertThat(test.callsTo("requirements")).isEqualTo(2);
                assertThat(test.callsTo("design")).isEqualTo(1);
                assertThat(test.count(Type.APPROVAL_REUSED)).isEqualTo(1);
            }
        }

        @Test
        void aTaskThatTheNewPlanDropsLeavesNoFilesBehind() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.advanceTo("release");
                test.agent.put("requirements", request -> artifact("spec", TestRun.SPEC.formatted("2")));
                test.agent.put("plan", request -> artifact("plan", """
                        tasks:
                          - { id: A, title: a, paths: [src/main/A.java], criteria: [X-1, X-2] }
                        """));
                test.run.amendRequest("less, please", "sai");

                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
                assertThat(test.fileNow("src/main/B.java")).isNull();
                assertThat(test.fileNow("src/main/A.java")).isNotNull();
            }
        }
    }

    @Nested
    class Guardrails {

        @Test
        void refusesWorkOutsideItsBoundaries() throws IOException {
            Map<String, String> attempts = Map.of(
                    "../escape.java", "unsafe path",
                    ".github/workflows/ci.yml", "is protected",
                    "src/test/ATest.java", "build stages may not write",
                    "src/main/Other.java", "outside the approved paths");
            int number = 0;
            for (Map.Entry<String, String> attempt : attempts.entrySet()) {
                try (TestRun test = new TestRun(home.resolve("case" + number++))) {
                    test.agent.put("build:A", request -> file(attempt.getKey(), "x"));
                    assertThat(test.finish()).isEqualTo(Status.FAILED);
                    assertThat(test.lastFailure()).contains(attempt.getValue());
                }
            }
        }

        @Test
        void refusesSecretsAndSwitchedOffTests() throws IOException {
            try (TestRun test = new TestRun(home.resolve("a"))) {
                test.agent.put("build:A", request -> file("src/main/A.java", "String key = \"AKIA" + "ABCDEFGHIJKLMNOP\";"));
                test.finish();
                assertThat(test.lastFailure()).contains("aws-access-key");
            }
            try (TestRun test = new TestRun(home.resolve("b"))) {
                test.agent.put("tests", request -> file("src/test/T.java", "@Tag(\"X-1\") @Tag(\"X-2\") @Disabled"));
                test.finish();
                assertThat(test.lastFailure()).contains("disabled-test");
            }
        }

        @Test
        void aSensitiveChangeWaitsForAPersonBeforeItTouchesTheWorkspace() throws IOException {
            try (TestRun test = new TestRun(home)) {
                String plan = TestRun.PLAN.formatted("1").replace("[src/main/A.java]", "[src/main/A.java, pom.xml]");
                test.agent.put("plan", request -> artifact("plan", plan));
                test.agent.put("build:A", request -> file("pom.xml", "<project/>"));

                test.advanceTo("build:A");

                assertThat(test.run.waiting()).containsExactly("build:A");
                assertThat(test.fileNow("pom.xml")).isNull();
                assertThat(test.finish()).isEqualTo(Status.COMPLETED);
            }
        }

        @Test
        void aReleasedMigrationCannotBeEdited() throws IOException {
            String migration = "src/main/resources/db/migration/V1__a.sql";
            Path base = home.resolve("base");
            Files.createDirectories(base.resolve(migration).getParent());
            Files.writeString(base.resolve(migration), "CREATE TABLE a (id INT);");
            try (TestRun test = new TestRun(home.resolve("run"), base, "")) {
                test.agent.put("plan", request -> artifact("plan",
                        TestRun.PLAN.formatted("1").replace("[src/main/A.java]", "[" + migration + "]")));
                test.agent.put("build:A", request -> file(migration, "CREATE TABLE b (id INT);"));

                assertThat(test.finish()).isEqualTo(Status.FAILED);
                assertThat(test.lastFailure()).contains("already released");
            }
        }

        @Test
        void aDestructiveMigrationStopsTheRelease() throws IOException {
            String migration = "src/main/resources/db/migration/V1__a.sql";
            try (TestRun test = new TestRun(home)) {
                test.agent.put("plan", request -> artifact("plan",
                        TestRun.PLAN.formatted("1").replace("[src/main/A.java]", "[" + migration + "]")));
                test.agent.put("build:A", request -> file(migration, "SELECT 1;\nDROP TABLE links;"));

                assertThat(test.finish()).isEqualTo(Status.FAILED);
                assertThat(test.lastFailure()).contains("destructive-sql in " + migration + ":2");
            }
        }

        @Test
        void refusesAPlanThatCannotRunSafely() throws IOException {
            Map<String, String> plans = Map.of(
                    TestRun.PLAN.formatted("1").replace("src/main/B.java", "src/main/A.java"), "write the same files",
                    TestRun.PLAN.formatted("1").replace("src/main/B.java", "src/main/**"), "write the same files",
                    TestRun.PLAN.formatted("1").replace("[X-2]", "[]"), "no task is responsible for X-2",
                    TestRun.PLAN.formatted("1").replace("[A, B]", "[A, Z]"), "unknown stage build:Z",
                    TestRun.PLAN.formatted("1").replace("id: A, ", "id: A, needs: [C], "), "dependency cycle");
            int number = 0;
            for (Map.Entry<String, String> plan : plans.entrySet()) {
                try (TestRun test = new TestRun(home.resolve("case" + number++))) {
                    test.agent.put("plan", request -> artifact("plan", plan.getKey()));
                    assertThat(test.finish()).isEqualTo(Status.FAILED);
                    assertThat(test.lastFailure()).contains(plan.getValue());
                }
            }
        }

        @Test
        void refusesAPlanThatReachesBeyondTheImpactAnalysis() throws IOException {
            Path base = home.resolve("base");
            Files.createDirectories(base.resolve("src/main/java"));
            Files.writeString(base.resolve("src/main/java/Known.java"), "class Known { }");
            Files.writeString(base.resolve("src/main/java/Stranger.java"), "class Stranger { }");
            try (TestRun test = new TestRun(home.resolve("run"), base, "")) {
                test.agent.put("requirements", request ->
                        artifact("spec", TestRun.SPEC.formatted("1") + "impactSeeds: [Known]\n"));
                test.agent.put("plan", request -> artifact("plan",
                        TestRun.PLAN.formatted("1").replace("src/main/A.java", "src/main/java/Stranger.java")));

                assertThat(test.finish()).isEqualTo(Status.FAILED);
                assertThat(test.lastFailure()).contains("impact analysis did not find");
            }
        }

        @Test
        void aTokenBudgetStopsTheRunButKeepsItsWork() throws IOException {
            try (TestRun test = new TestRun(home, null, "maxTokens: 1000000=>maxTokens: 10")) {
                test.agent.put("design", request -> new StageResult(
                        Map.of("design", "expensive"), null, null, 11));

                assertThat(test.finish()).isEqualTo(Status.STOPPED);
                assertThat(test.lastFailure()).contains("token budget");
                assertThat(test.statusOf("design")).isEqualTo(StageStatus.SUCCEEDED);
            }
        }

        @Test
        void anEditedLogIsDetected() throws IOException {
            try (TestRun test = new TestRun(home)) {
                test.engine().advance();
                assertThat(test.run.log().findTampering()).isEmpty();
                Path log = test.run.directory().resolve("events.jsonl");
                Files.writeString(log, Files.readString(log).replace("\"revision\":1", "\"revision\":2"));

                assertThat(test.run.log().findTampering()).hasValueSatisfying(
                        problem -> assertThat(problem).contains("event 4"));
            }
        }
    }

    private static String specAsking(String answers) {
        var matcher = Pattern.compile("Q1: \"?(\\d+)").matcher(answers);
        String answer = matcher.find() ? matcher.group(1) : "";
        return TestRun.SPEC.formatted(answer).replace("questions: []", """
                questions:
                  - { id: Q1, question: "How many?", whyItMatters: it does, options: ["5", "7"], recommended: "5", answer: "%s" }"""
                .formatted(answer));
    }
}
