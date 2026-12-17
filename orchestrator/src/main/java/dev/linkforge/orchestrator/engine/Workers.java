package dev.linkforge.orchestrator.engine;

import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.run.Run;
import dev.linkforge.orchestrator.worker.ImpactAnalyzer;
import dev.linkforge.orchestrator.worker.ReadinessChecker;
import dev.linkforge.orchestrator.worker.Releaser;
import dev.linkforge.orchestrator.worker.Reviewer;
import dev.linkforge.orchestrator.worker.Verifier;
import dev.linkforge.orchestrator.worker.Worker;
import java.util.HashMap;
import java.util.Map;

/** Picks who does a stage. Agents write. Tools measure, and are never replaced by an agent. */
public final class Workers {

    private final Worker agent;
    private final Worker fallbackAgent;
    private final Map<String, Worker> tools = new HashMap<>();

    public Workers(Run run, Worker agent, Worker fallbackAgent) {
        this.agent = agent;
        this.fallbackAgent = fallbackAgent;
        tools.put("impact", new ImpactAnalyzer());
        tools.put("verify", new Verifier(run));
        tools.put("review", new Reviewer(run));
        tools.put("readiness", new ReadinessChecker());
        tools.put("release", new Releaser(run));
    }

    /** Swaps a tool, for tests that should not start a real build. */
    Workers withTool(String name, Worker tool) {
        tools.put(name, tool);
        return this;
    }

    Worker forStage(StageDef stage, boolean fallback) {
        if (stage.worker().equals("agent")) {
            return fallback ? fallbackAgent : agent;
        }
        Worker tool = tools.get(stage.worker());
        if (tool == null) {
            throw new IllegalArgumentException("stage " + stage.id() + " names unknown worker " + stage.worker());
        }
        return tool;
    }

    boolean hasFallback(StageDef stage) {
        return stage.worker().equals("agent") && fallbackAgent != null;
    }
}
