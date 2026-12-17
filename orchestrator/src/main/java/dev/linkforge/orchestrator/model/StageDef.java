package dev.linkforge.orchestrator.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** One node of the pipeline graph. */
public record StageDef(
        String id,
        String worker,
        List<String> needs,
        List<String> inputs,
        List<String> outputs,
        List<String> entry,
        List<String> exit,
        Approval approval,
        boolean repair,
        boolean template) {

    public enum Approval {
        @JsonProperty("always") ALWAYS,
        @JsonProperty("on-trigger") ON_TRIGGER,
        @JsonProperty("never") NEVER
    }

    public StageDef {
        needs = Lists.orEmpty(needs);
        inputs = Lists.orEmpty(inputs);
        outputs = Lists.orEmpty(outputs);
        entry = Lists.orEmpty(entry);
        exit = Lists.orEmpty(exit);
        approval = approval == null ? Approval.ALWAYS : approval;
    }

    /** The part before the colon: "build:T1" is a "build" stage. */
    public String family() {
        int colon = id.indexOf(':');
        return colon < 0 ? id : id.substring(0, colon);
    }

    StageDef withIdAndNeeds(String newId, List<String> newNeeds) {
        return new StageDef(newId, worker, newNeeds, inputs, outputs, entry, exit, approval, repair, false);
    }
}
