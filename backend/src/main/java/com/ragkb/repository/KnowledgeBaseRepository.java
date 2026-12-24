package com.ragkb.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.KnowledgeBaseResponse;

/**
 * MySQL rag_meta access for knowledge_base. documentCount is aggregated from the document table
 * in the same query (all statuses).
 */
@Repository
public class KnowledgeBaseRepository {

    private static final String SELECT_COLUMNS = """
            SELECT kb.id, kb.name, kb.description, kb.created_at, kb.updated_at,
                   (SELECT COUNT(*) FROM document d WHERE d.kb_id = kb.id) AS document_count
            FROM knowledge_base kb
            """;

    private static final String ORDER_BY = " ORDER BY kb.created_at DESC";

    private final JdbcTemplate mysqlJdbcTemplate;

    public KnowledgeBaseRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public List<KnowledgeBaseResponse> findAll() {
        return mysqlJdbcTemplate.query(SELECT_COLUMNS + ORDER_BY, this::mapRow);
    }

    public Optional<KnowledgeBaseResponse> findById(String id) {
        List<KnowledgeBaseResponse> rows = mysqlJdbcTemplate.query(
                SELECT_COLUMNS + " WHERE kb.id = ?", this::mapRow, id);
        return rows.stream().findFirst();
    }

    public boolean existsById(String id) {
        Integer count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM knowledge_base WHERE id = ?", Integer.class, id);
        return count != null && count > 0;
    }

    public int insert(String id, String name, String description) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO knowledge_base (id, name, description) VALUES (?, ?, ?)",
                id, name, description);
    }

    public int update(String id, String name, String description) {
        return mysqlJdbcTemplate.update(
                "UPDATE knowledge_base SET name = ?, description = ? WHERE id = ?",
                name, description, id);
    }

    public int deleteById(String id) {
        return mysqlJdbcTemplate.update("DELETE FROM knowledge_base WHERE id = ?", id);
    }

    private KnowledgeBaseResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
        KnowledgeBaseResponse row = new KnowledgeBaseResponse();
        row.setId(rs.getString("id"));
        row.setName(rs.getString("name"));
        row.setDescription(rs.getString("description"));
        row.setDocumentCount(rs.getLong("document_count"));
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        row.setCreatedAt(created == null ? null : created.toLocalDateTime());
        row.setUpdatedAt(updated == null ? null : updated.toLocalDateTime());
        return row;
    }
}
