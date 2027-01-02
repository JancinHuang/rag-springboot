package com.ragkb.repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.ConversationResponse;

/**
 * MySQL rag_meta access for chat_session. Every read/ownership check is scoped by user_id;
 * legacy rows with user_id = NULL are intentionally invisible to all users (including ADMIN).
 */
@Repository
public class ChatSessionRepository {

    private final JdbcTemplate mysqlJdbcTemplate;

    public ChatSessionRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public Optional<String> findKbIdByIdAndUserId(String id, String userId) {
        List<String> rows = mysqlJdbcTemplate.query(
                "SELECT kb_id FROM chat_session WHERE id = ? AND user_id = ?",
                (rs, rowNum) -> rs.getString("kb_id"), id, userId);
        return rows.stream().findFirst();
    }

    public boolean existsByIdAndUserId(String id, String userId) {
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_session WHERE id = ? AND user_id = ?",
                Long.class, id, userId);
        return count != null && count > 0;
    }

    public Optional<String> findTitleByIdAndUserId(String id, String userId) {
        List<String> rows = mysqlJdbcTemplate.query(
                "SELECT title FROM chat_session WHERE id = ? AND user_id = ?",
                (rs, rowNum) -> rs.getString("title"), id, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
    }

    public int insert(String id, String kbId, String title, String userId) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO chat_session (id, kb_id, user_id, title) VALUES (?, ?, ?, ?)",
                id, kbId, userId, title);
    }

    public int touch(String id) {
        return mysqlJdbcTemplate.update(
                "UPDATE chat_session SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = ?", id);
    }

    public int updateTitle(String id, String title) {
        return mysqlJdbcTemplate.update(
                "UPDATE chat_session SET title = ? WHERE id = ?", title, id);
    }

    public List<ConversationResponse> findAllByUserId(String userId, int limit, int offset) {
        return mysqlJdbcTemplate.query(
                "SELECT id, kb_id, title, created_at, updated_at FROM chat_session "
                        + "WHERE user_id = ? ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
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
                userId, limit, offset);
    }

    public long countByUserId(String userId) {
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_session WHERE user_id = ?", Long.class, userId);
        return count == null ? 0 : count;
    }

    public int deleteById(String id) {
        return mysqlJdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", id);
    }
}
