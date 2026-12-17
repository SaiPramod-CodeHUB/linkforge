package dev.linkforge.orchestrator.model;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The boundaries of agent autonomy, read from policy.yaml. */
public record Policy(
        Limits limits,
        Map<String, List<String>> writable,
        List<String> protectedPaths,
        List<String> appendOnlyPaths,
        List<Trigger> approvalTriggers,
        List<ContentRule> deniedContent,
        List<ReviewRule> reviewRules,
        Verify verify) {

    public record Limits(
            int maxParallel, int maxAttempts, int maxRevisions, int maxRepairCycles, int maxFilesPerStage,
            int maxStageSeconds, int maxRunMinutes, long maxTokens, long backoffMillis) {
    }

    public record Trigger(String name, List<String> paths) {
    }

    public record ContentRule(String name, String pattern) {
    }

    public record ReviewRule(String name, String files, String pattern, Severity severity) {
    }

    public enum Severity { block, note }

    public record Verify(List<String> command) {
    }

    public static boolean matches(String glob, String path) {
        // "**/x" should also match "x" at the top level, which Java globs do not do.
        return FileSystems.getDefault().getPathMatcher("glob:" + glob).matches(Path.of(path))
                || (glob.startsWith("**/") && matches(glob.substring(3), path));
    }

    public static boolean matchesAny(List<String> globs, String path) {
        return globs.stream().anyMatch(glob -> matches(glob, path));
    }
}
