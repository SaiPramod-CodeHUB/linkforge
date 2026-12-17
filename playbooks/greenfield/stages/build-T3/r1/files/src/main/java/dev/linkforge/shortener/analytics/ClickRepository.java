package dev.linkforge.shortener.analytics;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ClickRepository {

    private final JdbcTemplate batch;
    private final JdbcClient jdbc;

    ClickRepository(JdbcTemplate batch, JdbcClient jdbc) {
        this.batch = batch;
        this.jdbc = jdbc;
    }

    void insertAll(List<Click> clicks) {
        batch.batchUpdate(
                "INSERT INTO clicks (code, clicked_at, referrer_host) VALUES (?, ?, ?)",
                clicks,
                clicks.size(),
                (statement, click) -> {
                    statement.setString(1, click.code());
                    statement.setObject(2, click.at().atOffset(ZoneOffset.UTC));
                    statement.setString(3, click.referrerHost());
                });
    }

    boolean linkExists(String code) {
        return jdbc.sql("SELECT COUNT(*) FROM links WHERE code = :code")
                .param("code", code).query(Long.class).single() > 0;
    }

    LinkStats statsFor(String code) {
        long total = jdbc.sql("SELECT COUNT(*) FROM clicks WHERE code = :code")
                .param("code", code).query(Long.class).single();
        Instant last = jdbc.sql("SELECT clicked_at FROM clicks WHERE code = :code ORDER BY clicked_at DESC LIMIT 1")
                .param("code", code)
                .query((row, n) -> row.getObject(1, OffsetDateTime.class).toInstant())
                .optional().orElse(null);
        List<LinkStats.Daily> daily = jdbc.sql("""
                        SELECT CAST(clicked_at AT TIME ZONE 'UTC' AS DATE) AS click_day, COUNT(*)
                        FROM clicks WHERE code = :code
                        GROUP BY click_day ORDER BY click_day DESC LIMIT 30""")
                .param("code", code)
                .query((row, n) -> new LinkStats.Daily(row.getObject(1, LocalDate.class), row.getLong(2)))
                .list();
        List<LinkStats.Referrer> referrers = jdbc.sql("""
                        SELECT COALESCE(referrer_host, 'direct') AS host, COUNT(*) AS hits
                        FROM clicks WHERE code = :code
                        GROUP BY host ORDER BY hits DESC, host LIMIT 10""")
                .param("code", code)
                .query((row, n) -> new LinkStats.Referrer(row.getString(1), row.getLong(2)))
                .list();
        return new LinkStats(code, total, last, daily, referrers);
    }
}
