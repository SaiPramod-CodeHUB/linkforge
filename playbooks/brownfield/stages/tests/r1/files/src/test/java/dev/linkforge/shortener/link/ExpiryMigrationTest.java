package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Upgrades a database that already holds version 1 data. */
class ExpiryMigrationTest {

    @Test
    @Tag("BF-4")
    void linksCreatedBeforeTheUpgradeNeverExpire() {
        var database = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        Flyway.configure().dataSource(database).target("1").load().migrate();
        JdbcClient jdbc = JdbcClient.create(database);
        jdbc.sql("""
                        INSERT INTO links (code, target_url, created_at)
                        VALUES ('old0001', 'https://example.com', TIMESTAMP WITH TIME ZONE '2025-01-01 00:00:00+00')""")
                .update();

        Flyway.configure().dataSource(database).load().migrate();

        Link old = new LinkRepository(jdbc).findByCode("old0001").orElseThrow();
        assertThat(old.expiresAt()).isNull();
        assertThat(old.isExpiredAt(Instant.MAX)).isFalse();
    }
}
