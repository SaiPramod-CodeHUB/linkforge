package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.Spec;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds what a change can reach, by reading the code instead of asking a model. From the types a
 * spec names, it follows "who uses this" links to every dependent type, then lists the endpoints,
 * tables and tests on the way. References are matched by type name, so it can report too much but
 * rarely too little. Reflection and wiring by name are not seen.
 */
public final class ImpactAnalyzer implements Worker {

    /** @param because the type that links this one to the change, or "named in the spec" */
    public record Affected(String type, String path, int distance, String because) {
    }

    public record Impact(
            boolean existingSystem, List<String> unknownSeeds, List<Affected> affected,
            List<String> endpoints, List<String> tables, List<String> tests) {

        public Impact {
            unknownSeeds = unknownSeeds == null ? List.of() : unknownSeeds;
            affected = affected == null ? List.of() : affected;
            endpoints = endpoints == null ? List.of() : endpoints;
            tables = tables == null ? List.of() : tables;
            tests = tests == null ? List.of() : tests;
        }
    }

    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);
    private static final Pattern IDENTIFIER = Pattern.compile("\\b[A-Z]\\w*\\b");
    private static final Pattern CLASS_MAPPING = Pattern.compile("@RequestMapping\\(\"([^\"]+)\"\\)");
    private static final Pattern METHOD_MAPPING =
            Pattern.compile("@(Get|Post|Put|Delete|Patch)Mapping(?:\\(\"([^\"]*)\"\\))?");
    private static final Pattern TABLE = Pattern.compile("\\b(?:FROM|INTO|UPDATE|JOIN)\\s+([a-z_]+)");

    @Override
    public String name() {
        return "impact-analyzer";
    }

    @Override
    public StageResult perform(Request request) {
        Spec spec = Yaml.read(request.inputs().get("spec"), Spec.class);
        return StageResult.ofArtifact("impact", Yaml.write(analyze(spec.impactSeeds(), request.files())));
    }

    static Impact analyze(List<String> seeds, Map<String, String> files) {
        Map<String, String> pathOf = new TreeMap<>();
        Map<String, String> codeOf = new TreeMap<>();
        files.forEach((path, content) -> {
            if (path.startsWith("src/main/java/") && path.endsWith(".java")) {
                pathOf.put(typeName(path), path);
                codeOf.put(typeName(path), COMMENT.matcher(content).replaceAll(" "));
            }
        });
        Map<String, Set<String>> usersOf = new TreeMap<>();
        codeOf.forEach((type, code) -> IDENTIFIER.matcher(code).results().map(match -> match.group())
                .filter(used -> codeOf.containsKey(used) && !used.equals(type))
                .forEach(used -> usersOf.computeIfAbsent(used, unseen -> new TreeSet<>()).add(type)));

        Map<String, Affected> affected = new TreeMap<>();
        Deque<String> open = new ArrayDeque<>();
        for (String seed : seeds) {
            if (pathOf.containsKey(seed) && !affected.containsKey(seed)) {
                affected.put(seed, new Affected(seed, pathOf.get(seed), 0, "named in the spec"));
                open.add(seed);
            }
        }
        while (!open.isEmpty()) {
            String type = open.poll();
            for (String user : usersOf.getOrDefault(type, Set.of())) {
                if (!affected.containsKey(user)) {
                    affected.put(user, new Affected(
                            user, pathOf.get(user), affected.get(type).distance() + 1, "uses " + type));
                    open.add(user);
                }
            }
        }

        Set<String> endpoints = new TreeSet<>();
        Set<String> tables = new TreeSet<>();
        for (String type : affected.keySet()) {
            endpoints.addAll(endpointsIn(codeOf.get(type)));
            TABLE.matcher(codeOf.get(type)).results().forEach(match -> tables.add(match.group(1)));
        }
        Set<String> tests = new TreeSet<>();
        files.forEach((path, content) -> {
            if (path.startsWith("src/test/java/")
                    && IDENTIFIER.matcher(content).results().anyMatch(match -> affected.containsKey(match.group()))) {
                tests.add(path);
            }
        });
        List<Affected> byDistance = new ArrayList<>(affected.values());
        byDistance.sort(Comparator.comparingInt(Affected::distance));
        return new Impact(!codeOf.isEmpty(),
                codeOf.isEmpty() ? List.of() : seeds.stream().filter(seed -> !pathOf.containsKey(seed)).toList(),
                byDistance, List.copyOf(endpoints), List.copyOf(tables), List.copyOf(tests));
    }

    private static List<String> endpointsIn(String code) {
        Matcher root = CLASS_MAPPING.matcher(code);
        String prefix = root.find() ? root.group(1) : "";
        return METHOD_MAPPING.matcher(code).results()
                .map(match -> match.group(1).toUpperCase() + " " + prefix
                        + (match.group(2) == null ? "" : match.group(2))).toList();
    }

    private static String typeName(String path) {
        return path.substring(path.lastIndexOf('/') + 1, path.length() - ".java".length());
    }
}
