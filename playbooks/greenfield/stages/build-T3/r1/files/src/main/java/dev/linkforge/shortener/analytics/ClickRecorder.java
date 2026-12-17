package dev.linkforge.shortener.analytics;

import dev.linkforge.shortener.LinkVisited;
import dev.linkforge.shortener.ShortenerProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Takes clicks off the redirect thread and writes them in batches. The queue is bounded: under
 * overload a click is dropped and counted, and the redirect still succeeds.
 */
@Component
class ClickRecorder implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ClickRecorder.class);
    private static final int BATCH_SIZE = 500;

    private final ClickRepository clicks;
    private final BlockingQueue<Click> queue;
    private final Counter dropped;
    private volatile boolean running;
    private Thread writer;

    ClickRecorder(ClickRepository clicks, ShortenerProperties properties, MeterRegistry metrics) {
        this.clicks = clicks;
        this.queue = new ArrayBlockingQueue<>(properties.clickQueueCapacity());
        this.dropped = Counter.builder("shortener.clicks.dropped")
                .description("Clicks lost to a full queue or a failed write")
                .register(metrics);
        metrics.gauge("shortener.clicks.queued", queue, BlockingQueue::size);
    }

    @EventListener
    void on(LinkVisited visit) {
        if (!queue.offer(new Click(visit.code(), visit.at(), referrerHost(visit.referrerHeader())))) {
            dropped.increment();
        }
    }

    @Override
    public void start() {
        running = true;
        writer = Thread.ofPlatform().name("click-writer").start(this::writeLoop);
    }

    /** Runs after the web server has stopped accepting requests, so the last clicks are flushed. */
    @Override
    public void stop() {
        running = false;
        try {
            writer.join(TimeUnit.SECONDS.toMillis(10));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void writeLoop() {
        List<Click> batch = new ArrayList<>(BATCH_SIZE);
        while (running || !queue.isEmpty()) {
            try {
                Click first = queue.poll(100, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                batch.add(first);
                queue.drainTo(batch, BATCH_SIZE - 1);
                clicks.insertAll(batch);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                dropped.increment(batch.size());
                log.error("Lost {} clicks: the batch could not be written", batch.size(), e);
            } finally {
                batch.clear();
            }
        }
    }

    /** Keeps the host only. Paths and query strings of referring pages can carry personal data. */
    static String referrerHost(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            String host = URI.create(header.strip()).getHost();
            return host == null || host.length() > 255 ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
