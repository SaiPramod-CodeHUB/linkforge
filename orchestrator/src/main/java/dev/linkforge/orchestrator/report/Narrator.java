package dev.linkforge.orchestrator.report;

import dev.linkforge.orchestrator.model.Hash;
import dev.linkforge.orchestrator.run.Event;

/** Says in one line what an event means. */
public final class Narrator {

    private Narrator() {
    }

    public static String line(Event event) {
        String stage = event.stage() == null ? "run" : event.stage();
        return String.format("%4d  %-13s %s", event.seq(), stage, describe(event));
    }

    static String describe(Event event) {
        return switch (event.type()) {
            case RUN_STARTED -> "started " + event.text("scenario") + " with the " + event.text("agent") + " agent";
            case RUN_RESUMED -> "resumed";
            case RUN_PAUSED -> "PAUSED, waiting for a person: " + String.join(", ", event.list("waitingFor"));
            case RUN_STOPPED -> "STOPPED: " + event.text("reason");
            case RUN_COMPLETED -> "COMPLETED at commit " + Hash.brief(event.text("commit"));
            case RUN_FAILED -> "FAILED: " + event.text("reason") + " (baseline restored: "
                    + event.text("baselineRestored") + ")";
            case INPUT_SET -> event.text("name") + " set by " + event.actor();
            case STAGE_STARTED -> "started by " + event.text("worker") + ", attempt " + event.text("attempt")
                    + ", revision " + event.text("revision");
            case STAGE_INTERRUPTED -> "was interrupted and will run again";
            case STAGE_DISCARDED -> "result discarded: " + event.text("reason");
            case STAGE_SUCCEEDED -> "done" + (event.text("commit") == null ? ""
                    : ", " + event.list("files").size() + " files in commit " + Hash.brief(event.text("commit")));
            case STAGE_INVALIDATED -> "REOPENED, input changed: " + String.join(", ", event.list("changedInputs"));
            case ATTEMPT_FAILED -> "attempt failed (" + event.text("kind") + "): "
                    + String.join("; ", event.list("reasons"));
            case FALLBACK_ENGAGED -> "FALLBACK agent takes over after " + event.text("after") + " failures";
            case REPAIR_REQUESTED -> "REPAIR by " + String.join(", ", event.list("targets")) + ": "
                    + String.join("; ", event.list("evidence"));
            case CHANGES_ROLLED_BACK -> "ROLLED BACK in commit " + Hash.brief(event.text("commit")) + ": "
                    + event.text("reason");
            case CLARIFICATION_REQUESTED -> "asks: " + String.join(", ", event.list("questions"));
            case APPROVAL_REQUESTED -> "needs approval of " + Hash.brief(event.text("subject")) + " ("
                    + String.join("; ", event.list("reasons")) + ")";
            case APPROVAL_GRANTED -> "approved by " + event.actor() + note(event.text("note"));
            case APPROVAL_REJECTED -> "REJECTED by " + event.actor() + ": " + event.text("reason");
            case APPROVAL_REUSED -> "same content was already approved";
        };
    }

    private static String note(String note) {
        return note == null || note.isBlank() ? "" : ": " + note;
    }
}
