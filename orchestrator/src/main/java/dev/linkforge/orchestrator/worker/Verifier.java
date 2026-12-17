package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.model.Yaml;
import dev.linkforge.orchestrator.run.Run;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/** Builds and tests the committed code in a clean checkout, then reads the test reports. */
public final class Verifier implements Worker {

    /** @param criteria acceptance criteria named by the test's JUnit tags */
    public record TestCase(String test, List<String> criteria, String failure) {

        public TestCase {
            criteria = criteria == null ? List.of() : criteria;
        }
    }

    /** @param compileErrors paths of files that did not compile */
    public record Verification(boolean passed, int tests, List<String> compileErrors, List<TestCase> cases) {

        public Verification {
            compileErrors = compileErrors == null ? List.of() : compileErrors;
            cases = cases == null ? List.of() : cases;
        }

        public List<TestCase> failures() {
            return cases.stream().filter(test -> test.failure() != null).toList();
        }
    }

    private static final Pattern COMPILE_ERROR = Pattern.compile("ERROR\\S* (?:\\S*?/)?(src/\\S+\\.java):\\[\\d+,");
    private static final Pattern TAGGED_TEST = Pattern.compile(
            "((?:@\\w+(?:\\((?:[^()\"]|\"(?:\\\\.|[^\"])*\")*\\))?\\s+)+)(?:public\\s+)?void\\s+(\\w+)\\s*\\(");
    private static final Pattern TAG = Pattern.compile("@Tag\\(\"([^\"]+)\"\\)");

    private final Run run;

    public Verifier(Run run) {
        this.run = run;
    }

    @Override
    public String name() {
        return "verifier";
    }

    @Override
    public StageResult perform(Request request) throws WorkerException, InterruptedException {
        Path checkout = run.directory().resolve("verify-" + System.nanoTime());
        Path buildLog = run.directory().resolve("last-build.log");
        run.workspace().exportTo(checkout);
        try {
            int exit = build(checkout, buildLog);
            Verification verification = report(checkout, exit, Files.readString(buildLog));
            if (exit != 0 && verification.failures().isEmpty() && verification.compileErrors().isEmpty()) {
                throw new WorkerException("the build broke before any test failed, see " + buildLog.getFileName());
            }
            return StageResult.ofArtifact("verification", Yaml.write(verification));
        } catch (IOException e) {
            throw new WorkerException("the build could not run: " + e.getMessage(), e);
        } finally {
            run.workspace().removeExport(checkout);
        }
    }

    private int build(Path checkout, Path buildLog) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(run.policy().verify().command());
        String maven = System.getenv("LINKFORGE_MVN");
        if (maven != null && command.getFirst().equals("mvn")) {
            command.set(0, maven);
        }
        Process process = new ProcessBuilder(command).directory(checkout.toFile())
                .redirectErrorStream(true).redirectOutput(buildLog.toFile()).start();
        try {
            return process.waitFor();
        } finally {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
    }

    private static Verification report(Path checkout, int exit, String log) throws IOException, WorkerException {
        Map<String, List<String>> tags = new LinkedHashMap<>();
        Path tests = checkout.resolve("src/test/java");
        if (Files.isDirectory(tests)) {
            try (Stream<Path> files = Files.walk(tests)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                    String type = file.getFileName().toString().replace(".java", "");
                    tagsIn(Files.readString(file)).forEach((method, found) -> tags.put(type + "." + method, found));
                }
            }
        }
        List<TestCase> cases = new ArrayList<>();
        Path reports = checkout.resolve("target/surefire-reports");
        if (Files.isDirectory(reports)) {
            try (Stream<Path> files = Files.list(reports)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".xml")).sorted().toList()) {
                    cases.addAll(casesIn(file, tags));
                }
            }
        }
        cases.sort(Comparator.comparing(TestCase::test));
        TreeSet<String> broken = new TreeSet<>();
        COMPILE_ERROR.matcher(log).results().forEach(match -> broken.add(match.group(1)));
        return new Verification(exit == 0, cases.size(), List.copyOf(broken), cases);
    }

    static Map<String, List<String>> tagsIn(String source) {
        Map<String, List<String>> tags = new LinkedHashMap<>();
        Matcher method = TAGGED_TEST.matcher(source);
        while (method.find()) {
            List<String> found = TAG.matcher(method.group(1)).results().map(match -> match.group(1)).toList();
            if (!found.isEmpty()) {
                tags.put(method.group(2), found);
            }
        }
        return tags;
    }

    private static List<TestCase> casesIn(Path report, Map<String, List<String>> tags) throws WorkerException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            NodeList nodes = factory.newDocumentBuilder().parse(report.toFile()).getElementsByTagName("testcase");
            List<TestCase> cases = new ArrayList<>();
            for (int i = 0; i < nodes.getLength(); i++) {
                Element node = (Element) nodes.item(i);
                String type = node.getAttribute("classname").replaceAll(".*\\.", "");
                // Parameterized tests are reported as "method(String)[3]".
                String name = node.getAttribute("name");
                String method = name.replaceAll("[^\\w].*$", "");
                cases.add(new TestCase(type + "." + name, tags.get(type + "." + method), failureOf(node)));
            }
            return cases;
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new WorkerException("cannot read " + report.getFileName(), e);
        }
    }

    private static String failureOf(Element testCase) {
        for (String kind : List.of("failure", "error")) {
            if (testCase.getElementsByTagName(kind).item(0) instanceof Element problem) {
                String message = problem.getAttribute("message").strip().replaceAll("\\s+", " ");
                String text = message.isEmpty() ? problem.getAttribute("type") : message;
                return text.length() > 300 ? text.substring(0, 300) : text;
            }
        }
        return null;
    }
}
