package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DestinationPolicyApiTest extends ServiceTest {

    @ParameterizedTest
    @Tag("AM-4")
    @ValueSource(strings = {
        "http://169.254.169.254/latest/meta-data", "http://localhost:8080/admin", "http://0x7f.1/",
        "http://user:secret@example.com/", "http://[::1]/"
    })
    void refusesDisguisedAndInternalTargets(String url) {
        assertThat(post("{\"url\":\"" + url + "\"}").statusCode()).isEqualTo(422);
    }
}
