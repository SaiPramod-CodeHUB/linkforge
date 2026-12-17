package dev.linkforge.shortener.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import dev.linkforge.shortener.LinkVisited;
import dev.linkforge.shortener.ShortenerProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ClickRecorderTest {

    private static final LinkVisited VISIT = new LinkVisited("abc1234", Instant.EPOCH, null);

    private final ClickRepository clicks = mock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final ClickRecorder recorder =
            new ClickRecorder(clicks, new ShortenerProperties("http://sho.rt", 7, 2), metrics);

    @Test
    @Tag("GF-6")
    void aFullQueueDropsAndCountsInsteadOfBlockingTheRedirect() {
        recorder.on(VISIT);
        recorder.on(VISIT);
        recorder.on(VISIT);

        assertThat(dropped()).isEqualTo(1);
        verifyNoInteractions(clicks);
    }

    @Test
    @Tag("GF-6")
    void shutdownFlushesQueuedClicks() {
        recorder.on(VISIT);
        recorder.start();
        recorder.stop();

        verify(clicks).insertAll(anyList());
        assertThat(dropped()).isZero();
    }

    @Test
    @Tag("GF-6")
    void aFailedWriteIsCountedNotHidden() {
        doThrow(new IllegalStateException("database is down")).when(clicks).insertAll(anyList());
        recorder.on(VISIT);
        recorder.start();
        recorder.stop();

        assertThat(dropped()).isEqualTo(1);
    }

    @Test
    void keepsOnlyTheHostOfAReferrer() {
        assertThat(ClickRecorder.referrerHost("https://A.example/path?token=x")).isEqualTo("a.example");
        assertThat(List.of("", "::not a uri::", "/relative")).allSatisfy(
                header -> assertThat(ClickRecorder.referrerHost(header)).isNull());
    }

    private double dropped() {
        return metrics.counter("shortener.clicks.dropped").count();
    }
}
