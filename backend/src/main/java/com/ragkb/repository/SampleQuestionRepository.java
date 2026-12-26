package com.ragkb.repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.SampleQuestionResponse;

/**
 * MySQL rag_meta access for sample_question (chat welcome-screen example questions per KB).
 */
@Repository
public class SampleQuestionRepository {

    private static final String SELECT_COLUMNS =
            "SELECT s.id, s.kb_id, kb.name AS kb_name, s.question, s.sort_order, s.created_at, s.updated_at "
                    + "FROM sample_question s LEFT JOIN knowledge_base kb ON kb.id = s.kb_id ";

    private final JdbcTemplate mysqlJdbcTemplate;

    public SampleQuestionRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public List<SampleQuestionResponse> findAll() {
        return mysqlJdbcTemplate.query(
                SELECT_COLUMNS + "ORDER BY kb.name ASC, s.sort_order ASC, s.created_at ASC, s.id ASC",
                this::mapRow);
    }

    public List<SampleQuestionResponse> findByKbId(String kbId) {
        return mysqlJdbcTemplate.query(
                SELECT_COLUMNS + "WHERE s.kb_id = ? ORDER BY s.sort_order ASC, s.created_at ASC, s.id ASC",
                this::mapRow, kbId);
    }

    public Optional<SampleQuestionResponse> findById(String id) {
        return mysqlJdbcTemplate.query(SELECT_COLUMNS + "WHERE s.id = ?", this::mapRow, id)
                .stream().findFirst();
    }

    public int insert(String id, String kbId, String question, int sortOrder) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO sample_question (id, kb_id, question, sort_order) VALUES (?, ?, ?, ?)",
                id, kbId, question, sortOrder);
    }

    public int update(String id, String kbId, String question, int sortOrder) {
        return mysqlJdbcTemplate.update(
                "UPDATE sample_question SET kb_id = ?, question = ?, sort_order = ? WHERE id = ?",
                kbId, question, sortOrder, id);
    }

    public int deleteById(String id) {
        return mysqlJdbcTemplate.update("DELETE FROM sample_question WHERE id = ?", id);
    }

    private SampleQuestionResponse mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        SampleQuestionResponse row = new SampleQuestionResponse();
        row.setId(rs.getString("id"));
        row.setKbId(rs.getString("kb_id"));
        row.setKbName(rs.getString("kb_name"));
        row.setQuestion(rs.getString("question"));
        row.setSortOrder(rs.getInt("sort_order"));
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        row.setCreatedAt(created == null ? null : created.toLocalDateTime());
        row.setUpdatedAt(updated == null ? null : updated.toLocalDateTime());
        return row;
    }
}
