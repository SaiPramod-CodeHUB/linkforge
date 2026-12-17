package dev.linkforge.orchestrator.worker;

import dev.linkforge.orchestrator.model.StageResult;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** Breaks a worker on purpose, to show and test recovery. Every failure says it was injected. */
public final class FaultyWorker implements Worker {

    public enum Kind {
        /** The worker fails, like a timeout or an outage. */
        error,
        /** The worker ignores feedback and repeats its first draft. */
        stubborn
    }

    /** @param times how many calls are affected */
    public record Fault(String stage, Kind kind, int times) {

        /** Parses "design=error*2" or "build:T4=stubborn". */
        public static Fault parse(String text) {
            var matcher = Pattern.compile("([\\w:]+)=(error|stubborn)(?:\\*(\\d+))?").matcher(text);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("a fault looks like design=error*2 or build:T4=stubborn");
            }
            int times = matcher.group(3) == null ? Integer.MAX_VALUE : Integer.parseInt(matcher.group(3));
            return new Fault(matcher.group(1), Kind.valueOf(matcher.group(2)), times);
        }
    }

    private final Worker delegate;
    private final List<Fault> faults;
    private final Map<Fault, AtomicInteger> used = new ConcurrentHashMap<>();

    public FaultyWorker(Worker delegate, List<Fault> faults) {
        this.delegate = delegate;
        this.faults = List.copyOf(faults);
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public StageResult perform(Request request) throws WorkerException, InterruptedException {
        for (Fault fault : faults) {
            if (fault.stage().equals(request.stage().id())
                    && used.computeIfAbsent(fault, unused -> new AtomicInteger()).incrementAndGet() <= fault.times()) {
                if (fault.kind() == Kind.error) {
                    throw new WorkerException("injected fault: the agent did not respond");
                }
                return delegate.perform(new Request(
                        request.scenario(), request.stage(), 1, request.inputs(), List.of(), request.files()));
            }
        }
        return delegate.perform(request);
    }
}
