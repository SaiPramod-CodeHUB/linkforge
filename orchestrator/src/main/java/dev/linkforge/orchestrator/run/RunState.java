package dev.linkforge.orchestrator.run;

import dev.linkforge.orchestrator.run.Event.Type;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The current state of a run, computed from its events and nothing else. */
public final class RunState {

    public enum Status { RUNNING, PAUSED, STOPPED, COMPLETED, FAILED }

    public enum StageStatus { PENDING, RUNNING, AWAITING_ANSWERS, AWAITING_APPROVAL, APPROVED, SUCCEEDED }

    public static final class Stage {
        private StageStatus status = StageStatus.PENDING;
        private int failures;
        private boolean onFallback;
        private String fingerprint;
        private String result;
        private String subject;
        private String changes;
        private Map<String, String> inputs = Map.of();
        private final List<String> feedback = new ArrayList<>();
        private final Set<String> approvedSubjects = new HashSet<>();

        public StageStatus status() {
            return status;
        }

        /** Failed attempts since the last success or change of agent. */
        public int failures() {
            return failures;
        }

        public boolean onFallback() {
            return onFallback;
        }

        public String fingerprint() {
            return fingerprint;
        }

        /** Store key of the latest result that passed its gates. */
        public String result() {
            return result;
        }

        public String subject() {
            return subject;
        }

        /** Store key of the change set now in the workspace, or null. */
        public String changes() {
            return changes;
        }

        /** Input hashes that the current result was made from. */
        public Map<String, String> inputs() {
            return inputs;
        }

        /** Why earlier versions of this work were sent back. Errors such as timeouts are not feedback. */
        public List<String> feedback() {
            return List.copyOf(feedback);
        }

        public boolean isApproved(String subjectHash) {
            return approvedSubjects.contains(subjectHash);
        }
    }

    private Status status = Status.RUNNING;
    private String scenario;
    private String agent;
    private int repairCycles;
    private long tokens;
    private Duration activeTime = Duration.ZERO;
    private Instant activeSince;
    private final Map<String, Stage> stages = new LinkedHashMap<>();
    private final Map<String, String> artifacts = new LinkedHashMap<>();

    public Status status() {
        return status;
    }

    public String scenario() {
        return scenario;
    }

    /** "recorded" or "claude". */
    public String agent() {
        return agent;
    }

    public int repairCycles() {
        return repairCycles;
    }

    public long tokens() {
        return tokens;
    }

    /** Time spent working, without the time spent waiting for people. */
    public Duration activeTime(Instant now) {
        return activeSince == null ? activeTime : activeTime.plus(Duration.between(activeSince, now));
    }

    public Stage stage(String id) {
        return stages.computeIfAbsent(id, unseen -> new Stage());
    }

    public Map<String, Stage> stages() {
        return stages;
    }

    /** Store keys of the current artifacts by name. */
    public Map<String, String> artifacts() {
        return artifacts;
    }

    void apply(Event event) {
        Stage stage = event.stage() == null ? null : stage(event.stage());
        switch (event.type()) {
            case RUN_STARTED -> {
                scenario = event.text("scenario");
                agent = event.text("agent");
                activeSince = event.time();
            }
            case RUN_RESUMED -> {
                status = Status.RUNNING;
                activeSince = event.time();
            }
            case RUN_PAUSED -> end(Status.PAUSED, event);
            case RUN_STOPPED -> end(Status.STOPPED, event);
            case RUN_COMPLETED -> end(Status.COMPLETED, event);
            case RUN_FAILED -> end(Status.FAILED, event);
            case INPUT_SET -> artifacts.put(event.text("name"), event.text("content"));
            case STAGE_STARTED -> {
                stage.status = StageStatus.RUNNING;
                String fingerprint = event.text("fingerprint");
                if (!fingerprint.equals(stage.fingerprint)) {
                    stage.feedback.clear();
                }
                stage.fingerprint = fingerprint;
                stage.inputs = event.map("inputs");
            }
            case STAGE_INTERRUPTED, STAGE_DISCARDED -> stage.status = StageStatus.PENDING;
            case STAGE_INVALIDATED -> {
                stage.status = StageStatus.PENDING;
                stage.failures = 0;
            }
            case ATTEMPT_FAILED -> {
                stage.status = StageStatus.PENDING;
                stage.failures++;
                if (!"error".equals(event.text("kind"))) {
                    stage.feedback.addAll(event.list("reasons"));
                }
                addTokens(event);
            }
            case FALLBACK_ENGAGED -> {
                stage.onFallback = true;
                stage.failures = 0;
            }
            case REPAIR_REQUESTED -> {
                stage.status = StageStatus.PENDING;
                repairCycles++;
                for (String target : event.list("targets")) {
                    Stage reopened = stage(target);
                    reopened.status = StageStatus.PENDING;
                    reopened.failures = 0;
                    reopened.feedback.addAll(event.list("evidence"));
                }
            }
            case CHANGES_ROLLED_BACK -> stage.changes = null;
            case CLARIFICATION_REQUESTED -> {
                stage.status = StageStatus.AWAITING_ANSWERS;
                stage.result = event.text("result");
                addTokens(event);
            }
            case APPROVAL_REQUESTED -> {
                stage.status = StageStatus.AWAITING_APPROVAL;
                stage.result = event.text("result");
                stage.subject = event.text("subject");
                addTokens(event);
            }
            case APPROVAL_GRANTED -> {
                stage.status = StageStatus.APPROVED;
                stage.approvedSubjects.add(event.text("subject"));
            }
            case APPROVAL_REUSED -> { }
            case APPROVAL_REJECTED -> {
                stage.status = StageStatus.PENDING;
                stage.feedback.add(event.text("reason"));
            }
            case STAGE_SUCCEEDED -> {
                stage.status = StageStatus.SUCCEEDED;
                stage.failures = 0;
                stage.result = event.text("result");
                stage.subject = event.text("subject");
                stage.changes = event.text("changes");
                artifacts.putAll(event.map("artifacts"));
                addTokens(event);
            }
        }
    }

    private void addTokens(Event event) {
        if (event.data().get("tokens") instanceof Number used) {
            tokens += used.longValue();
        }
    }

    private void end(Status newStatus, Event event) {
        status = newStatus;
        if (activeSince != null) {
            activeTime = activeTime.plus(Duration.between(activeSince, event.time()));
            activeSince = null;
        }
    }
}
