package dev.linkforge.orchestrator.run;

import dev.linkforge.orchestrator.model.Yaml;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Append-only file of events. It is both the audit trail and the only stored state of a run. */
public final class EventLog {

    private final Path file;
    private final Clock clock;
    private final List<Event> events;

    public EventLog(Path file, Clock clock) {
        this.file = file;
        this.clock = clock;
        this.events = read(file);
    }

    public Event append(Event.Type type, String stage, String actor, Map<String, Object> data) {
        Event event = Event.next(events.isEmpty() ? null : events.getLast(), clock.instant(), type, stage, actor, data);
        try {
            Files.writeString(file, Yaml.json(event) + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.SYNC);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        events.add(event);
        return event;
    }

    public List<Event> all() {
        return List.copyOf(events);
    }

    /** Describes the first broken link, or is empty when the log is intact. */
    public Optional<String> findTampering() {
        String previous = "";
        long seq = 1;
        for (Event event : read(file)) {
            if (event.seq() != seq || !event.previous().equals(previous) || !event.computeHash().equals(event.hash())) {
                return Optional.of("event " + seq + " does not match its hash or its predecessor");
            }
            previous = event.hash();
            seq++;
        }
        return Optional.empty();
    }

    private static List<Event> read(Path file) {
        List<Event> events = new ArrayList<>();
        if (Files.exists(file)) {
            try {
                for (String line : Files.readAllLines(file)) {
                    events.add(Yaml.fromJson(line, Event.class));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return events;
    }
}
