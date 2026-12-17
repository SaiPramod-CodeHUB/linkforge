package dev.linkforge.orchestrator.run;

import dev.linkforge.orchestrator.model.ChangeSet;
import dev.linkforge.orchestrator.model.Hash;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The git repository that a run works in. It is the baseline plus one layer of files per finished
 * stage. Removing a layer is how work is rolled back, and it adds a commit instead of rewriting
 * history.
 */
public final class Workspace {

    private static final String BASELINE = "baseline";

    private final Path root;
    private final Map<String, String> hashes = new ConcurrentHashMap<>();

    private List<String> baselineFiles;

    private Workspace(Path root) {
        this.root = root;
    }

    /** @param base directory to copy, or null to start from nothing */
    public static Workspace create(Path root, Path base) {
        try {
            Files.createDirectories(root);
            if (base != null) {
                copy(base, root);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Workspace workspace = new Workspace(root);
        workspace.git("init", "-q", "-b", "main");
        workspace.git("config", "user.name", "linkforge");
        workspace.git("config", "user.email", "linkforge@localhost");
        workspace.git("config", "commit.gpgsign", "false");
        workspace.git("config", "core.autocrlf", "false");
        workspace.git("add", "-A");
        workspace.git("commit", "-q", "--allow-empty", "-m", "baseline");
        workspace.git("tag", BASELINE);
        return workspace;
    }

    public static Workspace open(Path root) {
        return new Workspace(root);
    }

    public Path root() {
        return root;
    }

    /** Makes the tree equal to the baseline plus the layers, later layers winning, and commits it. */
    public String materialize(List<ChangeSet> layers, String message) {
        Map<String, String> wanted = new TreeMap<>();
        layers.forEach(layer -> wanted.putAll(layer.files()));
        Set<String> paths = new TreeSet<>(changedFiles());
        paths.addAll(wanted.keySet());
        try {
            for (String path : paths) {
                Path file = root.resolve(path);
                String content = wanted.containsKey(path) ? wanted.get(path) : baselineFile(path);
                if (content == null) {
                    Files.deleteIfExists(file);
                } else {
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, content);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        git("add", "-A");
        if (!git("status", "--porcelain").isBlank()) {
            git("commit", "-q", "-m", message);
        }
        return head();
    }

    public String head() {
        return git("rev-parse", "HEAD").strip();
    }

    public List<String> changedFiles() {
        return lines(git("diff", "--name-only", "--no-renames", BASELINE, "HEAD"));
    }

    public synchronized List<String> baselineFiles() {
        if (baselineFiles == null) {
            baselineFiles = lines(git("ls-tree", "-r", "--name-only", BASELINE));
        }
        return baselineFiles;
    }

    public List<String> files() {
        return lines(git("ls-tree", "-r", "--name-only", "HEAD"));
    }

    /** Content in the baseline, or null when the file did not exist. */
    public String baselineFile(String path) {
        return baselineFiles().contains(path) ? git("show", BASELINE + ":" + path) : null;
    }

    public String baselineHash() {
        return hashes.computeIfAbsent(BASELINE, name -> treeHash(name, false));
    }

    public String hash() {
        return hashes.computeIfAbsent("tree " + head(), key -> treeHash("HEAD", false));
    }

    /** Ignores Markdown, so that documentation work does not force the tests to run again. */
    public String sourceHash() {
        return hashes.computeIfAbsent("source " + head(), key -> treeHash("HEAD", true));
    }

    private String treeHash(String revision, boolean sourceOnly) {
        return Hash.of(String.join("\n", lines(git("ls-tree", "-r", revision)).stream()
                .filter(line -> !sourceOnly || !line.endsWith(".md")).toList()));
    }

    public void tag(String name) {
        git("tag", "-f", name);
    }

    /** Checks the current commit out somewhere else, so a build cannot see or leave stray files. */
    public void exportTo(Path target) {
        git("worktree", "add", "-q", "--detach", target.toAbsolutePath().toString(), "HEAD");
    }

    public void removeExport(Path target) {
        git("worktree", "remove", "--force", target.toAbsolutePath().toString());
    }

    private String git(String... arguments) {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(arguments));
        try {
            Process process = new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) {
                throw new IllegalStateException(String.join(" ", command) + " failed: " + output);
            }
            return output;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted during " + command, e);
        }
    }

    private static List<String> lines(String output) {
        return output.lines().filter(line -> !line.isBlank()).toList();
    }

    /** Copies source files only: no build output, no local data and no git history. */
    public static void copy(Path from, Path to) throws IOException {
        Set<String> skipped = Set.of(".git", "target", "data");
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path relative = from.relativize(file);
                boolean skip = false;
                for (Path part : relative) {
                    skip |= skipped.contains(part.toString());
                }
                if (!skip) {
                    Path target = to.resolve(relative.toString());
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
}
