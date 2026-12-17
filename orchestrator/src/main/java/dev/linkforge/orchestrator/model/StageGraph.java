package dev.linkforge.orchestrator.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A validated dependency graph of stages, kept in a stable topological order. */
public final class StageGraph {

    private final Map<String, StageDef> stages;

    private StageGraph(Map<String, StageDef> ordered) {
        this.stages = ordered;
    }

    /** @throws IllegalArgumentException for duplicate ids, unknown dependencies or a cycle */
    public static StageGraph of(Collection<StageDef> definitions) {
        Map<String, StageDef> byId = new LinkedHashMap<>();
        for (StageDef stage : definitions) {
            if (byId.put(stage.id(), stage) != null) {
                throw new IllegalArgumentException("stage " + stage.id() + " is defined twice");
            }
        }
        Map<String, StageDef> ordered = new LinkedHashMap<>();
        while (ordered.size() < byId.size()) {
            int before = ordered.size();
            for (StageDef stage : byId.values()) {
                for (String need : stage.needs()) {
                    if (!byId.containsKey(need)) {
                        throw new IllegalArgumentException("stage " + stage.id() + " needs unknown stage " + need);
                    }
                }
                if (ordered.keySet().containsAll(stage.needs())) {
                    ordered.putIfAbsent(stage.id(), stage);
                }
            }
            if (ordered.size() == before) {
                Set<String> stuck = new HashSet<>(byId.keySet());
                stuck.removeAll(ordered.keySet());
                throw new IllegalArgumentException("dependency cycle among " + stuck.stream().sorted().toList());
            }
        }
        return new StageGraph(ordered);
    }

    /** Replaces the template stage with one stage per task. */
    public StageGraph expand(Plan plan) {
        List<StageDef> expanded = new ArrayList<>();
        List<String> taskStages = plan.tasks().stream().map(Plan.Task::stageId).toList();
        for (StageDef stage : stages.values()) {
            if (stage.template()) {
                for (Plan.Task task : plan.tasks()) {
                    List<String> needs = new ArrayList<>(stage.needs());
                    task.needs().forEach(id -> needs.add("build:" + id));
                    expanded.add(stage.withIdAndNeeds(task.stageId(), needs));
                }
            } else {
                List<String> needs = new ArrayList<>();
                for (String need : stage.needs()) {
                    if (stages.get(need).template()) {
                        needs.addAll(taskStages);
                    } else {
                        needs.add(need);
                    }
                }
                expanded.add(new StageDef(stage.id(), stage.worker(), needs, stage.inputs(), stage.outputs(),
                        stage.entry(), stage.exit(), stage.approval(), stage.repair(), false));
            }
        }
        return of(expanded);
    }

    public Collection<StageDef> inOrder() {
        return stages.values();
    }

    public StageDef get(String id) {
        StageDef stage = stages.get(id);
        if (stage == null) {
            throw new IllegalArgumentException("no stage called " + id);
        }
        return stage;
    }

    public boolean contains(String id) {
        return stages.containsKey(id);
    }

    /** Everything that must finish before this stage, directly or not. */
    public Set<String> ancestorsOf(String id) {
        Set<String> seen = new HashSet<>();
        Deque<String> open = new ArrayDeque<>(get(id).needs());
        while (!open.isEmpty()) {
            String next = open.pop();
            if (seen.add(next)) {
                open.addAll(get(next).needs());
            }
        }
        return seen;
    }
}
