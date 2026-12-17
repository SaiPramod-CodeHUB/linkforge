package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.StageDef;
import dev.linkforge.orchestrator.model.StageResult;
import java.util.List;
import java.util.Map;

/** Does the work of one stage: an agent that proposes, or a tool that measures. */
public interface Worker {

    /**
     * @param revision 1 for the first version, and one more each time the work was sent back
     * @param feedback why earlier versions were sent back
     * @param files the workspace when the stage started. Workers cannot write to it
     */
    record Request(
            String scenario,
            StageDef stage,
            int revision,
            Map<String, String> inputs,
            List<String> feedback,
            Map<String, String> files) {
    }

    String name();

    StageResult perform(Request request) throws WorkerException, InterruptedException;

    /** The worker could not do the job. Bad work is not an exception: the exit gates judge it. */
    final class WorkerException extends Exception {
        private static final long serialVersionUID = 1L;

        public WorkerException(String message) {
            super(message);
        }

        public WorkerException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
