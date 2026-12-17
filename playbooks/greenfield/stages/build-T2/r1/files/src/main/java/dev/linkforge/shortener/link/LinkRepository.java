package dev.linkforge.shortener.link;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class LinkRepository {

    private final JdbcClient jdbc;

    LinkRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the link and reports whether the code was free. The primary key decides, so two
     * concurrent requests can never both win the same code.
     */
    public boolean insertIfCodeIsFree(Link link) {
        try {
            jdbc.sql("INSERT INTO links (code, target_url, created_at) VALUES (:code, :url, :createdAt)")
                    .param("code", link.code())
                    .param("url", link.targetUrl())
                    .param("createdAt", link.createdAt().atOffset(ZoneOffset.UTC))
                    .update();
            return true;
        } catch (DuplicateKeyException taken) {
            return false;
        }
    }

    public Optional<Link> findByCode(String code) {
        return jdbc.sql("SELECT code, target_url, created_at FROM links WHERE code = :code")
                .param("code", code)
                .query(LinkRepository::toLink)
                .optional();
    }

    private static Link toLink(ResultSet row, int rowNumber) throws SQLException {
        return new Link(
                row.getString("code"),
                row.getString("target_url"),
                row.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
