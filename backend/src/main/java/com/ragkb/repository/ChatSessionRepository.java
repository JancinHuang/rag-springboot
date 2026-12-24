package com.ragkb.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * MySQL rag_meta access for chat_session.
 */
@Repository
public class ChatSessionRepository {

    private final JdbcTemplate mysqlJdbcTemplate;

    public ChatSessionRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public boolean existsById(String id) {
        Integer count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_session WHERE id = ?", Integer.class, id);
        return count != null && count > 0;
    }

    public Optional<String> findKbIdById(String id) {
        List<String> rows = mysqlJdbcTemplate.query(
                "SELECT kb_id FROM chat_session WHERE id = ?",
                (rs, rowNum) -> rs.getString("kb_id"), id);
        return rows.stream().findFirst();
    }

    public int insert(String id, String kbId, String title) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO chat_session (id, kb_id, title) VALUES (?, ?, ?)",
                id, kbId, title);
    }

    public int touch(String id) {
        return mysqlJdbcTemplate.update(
                "UPDATE chat_session SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = ?", id);
    }
}
