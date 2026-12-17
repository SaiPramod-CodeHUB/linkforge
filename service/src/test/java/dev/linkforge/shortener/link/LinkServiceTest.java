package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.linkforge.shortener.ShortenerProperties;
import java.time.Clock;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class LinkServiceTest {

    private final LinkRepository links = mock();
    private final CodeGenerator codes = mock();
    private final LinkService service = new LinkService(
            links, codes, new UrlRules(new ShortenerProperties("http://sho.rt", 7, 10)), Clock.systemUTC());

    @Test
    @Tag("GF-4")
    void retriesWithANewCodeWhenTheFirstIsTaken() {
        when(codes.next()).thenReturn("taken00", "free000");
        when(links.insertIfCodeIsFree(any())).thenReturn(false, true);

        assertThat(service.create("https://example.com", null).code()).isEqualTo("free000");
    }

    @Test
    @Tag("GF-4")
    void givesUpAfterABoundedNumberOfCollisions() {
        when(codes.next()).thenReturn("taken00");
        when(links.insertIfCodeIsFree(any())).thenReturn(false);

        assertThatThrownBy(() -> service.create("https://example.com", null)).isInstanceOf(IllegalStateException.class);
        verify(links, times(5)).insertIfCodeIsFree(any());
    }
}
