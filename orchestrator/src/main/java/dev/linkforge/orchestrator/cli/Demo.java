package dev.linkforge.orchestrator.cli;

import dev.linkforge.orchestrator.engine.Engine;
import dev.linkforge.orchestrator.engine.Workers;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.run.RunState;
import dev.linkforge.orchestrator.run.RunState.StageStatus;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Plays the people in a scenario. The log names the actor "human:demo script", so a scripted
 * approval can never be mistaken for a real one.
 */
public final class Demo {

    static final String ACTOR = "demo script";

    /** One thing a person does when the run pauses at a stage. Without one, the script approves. */
    public record Action(String at, Map<String, String> answer, String reject, String note) {
    }

    /** @param base the scenario whose released code this one starts from, or null */
    public record Scenario(String title, String base, List<Action> people) {

        public Scenario {
            people = people == null ? List.of() : people;
        }

        static Scenario parse(String yaml) {
            return Yaml.read(yaml, Scenario.class);
        }
    }

    private Demo() {
    }

    public static RunState.Status play(Run run, Workers workers, Scenario scenario, Consumer<Run> afterEachStep) {
        Deque<Action> script = new ArrayDeque<>(scenario.people());
        Engine engine = new Engine(run, workers);
        RunState.Status status = engine.advance();
        afterEachStep.accept(run);
        while (status == RunState.Status.PAUSED) {
            for (String stage : run.waiting()) {
                act(run, stage, script);
            }
            status = engine.advance();
            afterEachStep.accept(run);
        }
        return status;
    }

    private static void act(Run run, String stage, Deque<Action> script) {
        Action action = !script.isEmpty() && script.peek().at().equals(stage) ? script.poll() : null;
        if (action != null && action.answer() != null) {
            run.answer(action.answer(), ACTOR);
        } else if (action != null && action.reject() != null) {
            run.reject(stage, ACTOR, action.reject());
        } else if (run.state().stage(stage).status() == StageStatus.AWAITING_APPROVAL) {
            run.approve(stage, ACTOR, action == null ? "" : action.note());
        } else {
            throw new IllegalStateException("the scenario script has no answer for " + stage);
        }
    }
}
