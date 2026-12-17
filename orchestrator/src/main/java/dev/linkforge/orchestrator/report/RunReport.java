package dev.linkforge.orchestrator.report;

import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageResult;
import dev.linkforge.orchestrator.run.Event;
import dev.linkforge.orchestrator.run.Event.Type;
import dev.linkforge.orchestrator.run.Run;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Turns the event log of a run into a Markdown summary and an HTML timeline. */
public final class RunReport {

    private record Bar(String stage, Duration from, Duration to, String outcome, String detail) {
    }

    private final Run run;
    private final List<Event> events;

    public RunReport(Run run) {
        this.run = run;
        this.events = run.log().all();
    }

    public String markdown() {
        StringBuilder text = new StringBuilder("# Run " + run.id() + "\n\n");
        text.append("Computed from `events.jsonl`. Log check: ")
                .append(run.log().findTampering().orElse("intact")).append(".\n\n");
        text.append(Metrics.table(Map.of(run.id(), Metrics.of(events))));
        text.append("\n## Graph\n\n```mermaid\nflowchart LR\n");
        for (StageDef stage : run.graph().inOrder()) {
            stage.needs().forEach(need -> text.append("    ").append(node(need)).append(" --> ")
                    .append(node(stage.id())).append('\n'));
        }
        text.append("```\n\n## Decisions by people\n\n");
        events.stream().filter(event -> event.actor().startsWith("human:")).forEach(event -> text.append("- ")
                .append(event.stage() == null ? "" : "**" + event.stage() + "** ")
                .append(Narrator.describe(event)).append('\n'));
        text.append("\n## Decisions by agents\n\n| Stage | Choice | Because | Instead of |\n|---|---|---|---|\n");
        for (StageDef stage : run.graph().inOrder()) {
            if (run.state().stage(stage.id()).result() != null) {
                for (StageResult.Decision decision : run.stageResult(stage.id()).decisions()) {
                    text.append("| ").append(stage.id()).append(" | ").append(decision.choice()).append(" | ")
                            .append(decision.because()).append(" | ").append(decision.insteadOf()).append(" |\n");
                }
            }
        }
        text.append("\n## What happened\n\n```text\n");
        events.forEach(event -> text.append(Narrator.line(event)).append('\n'));
        return text.append("```\n").toString();
    }

    private static String node(String stage) {
        return stage.replace(':', '_');
    }

    /** One page, no scripts and no external files, so it can be opened offline or attached. */
    public String html() {
        List<Bar> bars = bars();
        Duration end = bars.stream().map(Bar::to).max(Duration::compareTo).orElse(Duration.ofSeconds(1));
        Map<String, List<Bar>> lanes = new LinkedHashMap<>();
        run.graph().inOrder().forEach(stage -> lanes.put(stage.id(), new ArrayList<>()));
        bars.forEach(bar -> lanes.computeIfAbsent(bar.stage(), unseen -> new ArrayList<>()).add(bar));
        Metrics metrics = Metrics.of(events);

        StringBuilder page = new StringBuilder(HEAD.replace("{title}", escape(run.id())));
        page.append("<h1>").append(escape(run.id())).append("</h1><p class=\"sub\">").append(metrics.outcome())
                .append(" after ").append(Metrics.seconds(metrics.total().minus(metrics.waiting())))
                .append(" of work. Waiting for people is cut out of the timeline.</p><ul class=\"figures\">");
        figure(page, metrics.stageRuns(), "stage runs");
        figure(page, metrics.failedAttempts(), "failed attempts");
        figure(page, metrics.repairs(), "repairs");
        figure(page, metrics.rollbacks(), "rollbacks");
        figure(page, metrics.reopened(), "reopened");
        figure(page, metrics.approvals(), "approvals");
        page.append("</ul><h2>Timeline</h2><div class=\"scroll\"><div class=\"chart\">");
        lanes.forEach((stage, laneBars) -> {
            page.append("<div class=\"name\">").append(escape(stage)).append("</div><div class=\"lane\">");
            for (Bar bar : laneBars) {
                page.append(String.format(Locale.ROOT,
                        "<span class=\"bar %s\" style=\"left:%.2f%%;width:%.2f%%\" title=\"%s\"></span>",
                        bar.outcome(), Math.min(99.4, share(bar.from(), end)), Math.max(0.6, share(bar.to().minus(bar.from()), end)),
                        escape(bar.stage() + " " + Metrics.seconds(bar.to().minus(bar.from())) + " " + bar.detail())));
            }
            page.append("</div>");
        });
        page.append("</div></div><p class=\"key\"><span class=\"bar ok\"></span> done ")
                .append("<span class=\"bar human\"></span> handed to a person ")
                .append("<span class=\"bar bad\"></span> failed or sent back</p><h2>Event log</h2><ol>");
        for (Event event : events) {
            page.append("<li class=\"").append(tone(event.type())).append("\"><b>")
                    .append(escape(event.stage() == null ? "run" : event.stage())).append("</b> ")
                    .append(escape(Narrator.describe(event))).append("</li>");
        }
        return page.append("</ol></main></body></html>\n").toString();
    }

    private static void figure(StringBuilder page, int value, String label) {
        page.append("<li><b>").append(value).append("</b> ").append(label).append("</li>");
    }

    private static double share(Duration part, Duration whole) {
        return 100.0 * part.toMillis() / Math.max(1, whole.toMillis());
    }

    private static String tone(Type type) {
        return switch (type) {
            case ATTEMPT_FAILED, REPAIR_REQUESTED, CHANGES_ROLLED_BACK, RUN_FAILED, APPROVAL_REJECTED -> "bad";
            case APPROVAL_REQUESTED, APPROVAL_GRANTED, CLARIFICATION_REQUESTED, RUN_PAUSED -> "human";
            default -> "";
        };
    }

    /** Stage executions on a clock that stands still while the run waits for a person. */
    private List<Bar> bars() {
        List<Bar> bars = new ArrayList<>();
        Map<String, Duration> open = new LinkedHashMap<>();
        Instant start = events.getFirst().time();
        Instant idleSince = null;
        Duration idle = Duration.ZERO;
        for (Event event : events) {
            if (event.type() == Type.RUN_PAUSED || event.type() == Type.RUN_STOPPED) {
                idleSince = event.time();
            } else if (event.type() == Type.RUN_RESUMED && idleSince != null) {
                idle = idle.plus(Duration.between(idleSince, event.time()));
                idleSince = null;
            }
            Duration now = Duration.between(start, event.time()).minus(idle);
            String outcome = switch (event.type()) {
                case STAGE_SUCCEEDED -> "ok";
                case APPROVAL_REQUESTED, CLARIFICATION_REQUESTED -> "human";
                case ATTEMPT_FAILED, REPAIR_REQUESTED, STAGE_INTERRUPTED, STAGE_DISCARDED -> "bad";
                default -> null;
            };
            if (event.type() == Type.STAGE_STARTED) {
                open.put(event.stage(), now);
            } else if (outcome != null && open.containsKey(event.stage())) {
                bars.add(new Bar(event.stage(), open.remove(event.stage()), now, outcome, Narrator.describe(event)));
            }
        }
        return bars;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static final String HEAD = """
            <!DOCTYPE html>
            <html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>{title}</title><style>
            :root{color-scheme:light dark;--ink:#1d2430;--dim:#5b6678;--page:#f7f8fa;--line:#d9dee7;
            --ok:#2c7a5b;--human:#b7791f;--bad:#c0392b}
            @media (prefers-color-scheme:dark){:root{--ink:#e6e9ef;--dim:#9aa5b8;--page:#151a22;--line:#2c3543;
            --ok:#4fb58b;--human:#e0a94a;--bad:#ef7567}}
            body{margin:0;background:var(--page);color:var(--ink);font:15px/1.5 system-ui,sans-serif}
            main{max-width:1000px;margin:auto;padding:28px 18px}h1{margin:0;font-size:26px}
            h2{font-size:17px;margin:28px 0 10px}.sub,.key{color:var(--dim);margin:4px 0}
            .figures{display:flex;flex-wrap:wrap;gap:8px 22px;list-style:none;padding:0}
            .scroll{overflow-x:auto}.chart{display:grid;grid-template-columns:max-content 1fr;min-width:620px}
            .name{padding:4px 14px 4px 0;font-family:ui-monospace,monospace;font-size:13px}
            .lane{position:relative;border-bottom:1px solid var(--line)}
            .bar{display:inline-block;height:14px;border-radius:3px}.lane .bar{position:absolute;top:7px}
            .key .bar{width:14px;vertical-align:-2px;margin-left:10px}
            .ok{background:var(--ok)}.bar.human{background:var(--human)}.bar.bad{background:var(--bad)}
            ol{padding-left:2.4em;font-size:14px;overflow-wrap:anywhere}li.bad b{color:var(--bad)}
            li.human b{color:var(--human)}
            </style></head><body><main>""";
}
