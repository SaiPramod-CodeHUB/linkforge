package dev.linkforge.orchestrator.model;

import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/** Whole files that one stage wants in the workspace. Agents propose it, only the engine applies it. */
public record ChangeSet(SortedMap<String, String> files) {

    public static final ChangeSet NONE = new ChangeSet(new TreeMap<>());

    public static ChangeSet of(Map<String, String> files) {
        return new ChangeSet(new TreeMap<>(files));
    }

    public boolean isEmpty() {
        return files.isEmpty();
    }
}
