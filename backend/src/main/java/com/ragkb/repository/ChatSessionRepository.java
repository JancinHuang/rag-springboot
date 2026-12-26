package com.ragkb.repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.ConversationResponse;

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

    public Optional<String> findTitleById(String id) {
        List<String> rows = mysqlJdbcTemplate.query(
                "SELECT title FROM chat_session WHERE id = ?",
                (rs, rowNum) -> rs.getString("title"), id);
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

    public int updateTitle(String id, String title) {
        return mysqlJdbcTemplate.update(
                "UPDATE chat_session SET title = ? WHERE id = ?", title, id);
    }

    public List<ConversationResponse> findAll(int limit, int offset) {
        return mysqlJdbcTemplate.query(
                "SELECT id, kb_id, title, created_at, updated_at FROM chat_session "
                        + "ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    ConversationResponse row = new ConversationResponse();
                    row.setId(rs.getString("id"));
                    row.setKbId(rs.getString("kb_id"));
                    row.setTitle(rs.getString("title"));
                    Timestamp created = rs.getTimestamp("created_at");
                    Timestamp updated = rs.getTimestamp("updated_at");
                    row.setCreatedAt(created == null ? null : created.toLocalDateTime());
                    row.setUpdatedAt(updated == null ? null : updated.toLocalDateTime());
                    return row;
                },
                limit, offset);
    }

    public long countAll() {
        Long count = mysqlJdbcTemplate.queryForObject("SELECT COUNT(*) FROM chat_session", Long.class);
        return count == null ? 0 : count;
    }

    public int deleteById(String id) {
        return mysqlJdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", id);
    }
}
