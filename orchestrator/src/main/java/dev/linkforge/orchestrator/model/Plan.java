package dev.linkforge.orchestrator.model;

import java.util.List;
import java.util.Map;

/** The decomposition of one spec into build tasks. */
public record Plan(List<Task> tasks) {

    /**
     * Everything a build stage may know. It is a slice of the plan, so changing one task leaves
     * the others up to date.
     *
     * @param paths files or globs that the task may write
     * @param criteria acceptance criteria that the task is responsible for
     */
    public record Task(
            String id,
            String title,
            List<String> needs,
            List<String> paths,
            List<String> criteria,
            Map<String, String> parameters,
            String instructions) {

        public Task {
            needs = Lists.orEmpty(needs);
            paths = Lists.orEmpty(paths);
            criteria = Lists.orEmpty(criteria);
            parameters = parameters == null ? Map.of() : parameters;
        }

        public String stageId() {
            return "build:" + id;
        }
    }

    public Plan {
        tasks = Lists.orEmpty(tasks);
    }
}
