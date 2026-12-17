package dev.linkforge.shortener.abuse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import java.net.http.HttpResponse;
import java.util.Properties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "shortener.abuse.create-limit-per-minute=3")
class AbuseApiTest extends ServiceTest {

    @Test
    @Tag("AM-1")
    @Tag("AM-3")
    void aClientOverTheLimitIsToldWhenToRetryAndRedirectsKeepWorking() {
        String code = shorten("https://example.com/1");
        shorten("https://example.com/2");
        shorten("https://example.com/3");

        HttpResponse<String> refused = post("{\"url\":\"https://example.com/4\"}");

        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(refused.headers().firstValue("Retry-After")).contains("20");
        for (int i = 0; i < 20; i++) {
            assertThat(get("/" + code).statusCode()).isEqualTo(302);
        }
    }

    @Test
    @Tag("AM-6")
    void theShippedLimitIsTheApprovedOne() {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yaml"));
        Properties shipped = yaml.getObject();

        assertThat(shipped).containsEntry("shortener.abuse.create-limit-per-minute", @@createLimitPerMinute@@);
    }
}
