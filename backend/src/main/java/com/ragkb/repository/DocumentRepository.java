package com.ragkb.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.DocumentRecord;

/**
 * MySQL rag_meta access for document. Status transitions use conditional UPDATEs
 * (WHERE id = ? AND status = expected) so concurrent delete/recovery cannot overwrite state.
 */
@Repository
public class DocumentRepository {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PARSING = "PARSING";
    public static final String STATUS_CHUNKING = "CHUNKING";
    public static final String STATUS_EMBEDDING = "EMBEDDING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    private static final String SELECT_COLUMNS = """
            SELECT id, kb_id, filename, mime_type, size_bytes, storage_path,
                   status, error_message, chunk_count, created_at, updated_at
            FROM document
            """;

    private final JdbcTemplate mysqlJdbcTemplate;

    public DocumentRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public int insert(String id, String kbId, String filename, String mimeType,
                      long sizeBytes, String storagePath) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO document (id, kb_id, filename, mime_type, size_bytes, storage_path, status, chunk_count) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
                id, kbId, filename, mimeType, sizeBytes, storagePath, STATUS_PENDING);
    }

    public Optional<DocumentRecord> findById(String id) {
        List<DocumentRecord> rows = mysqlJdbcTemplate.query(
                SELECT_COLUMNS + " WHERE id = ?", this::mapRow, id);
        return rows.stream().findFirst();
    }

    public List<DocumentRecord> findByKbId(String kbId, int limit, int offset) {
        return mysqlJdbcTemplate.query(
                SELECT_COLUMNS + " WHERE kb_id = ? ORDER BY created_at DESC LIMIT ? OFFSET ?",
                this::mapRow, kbId, limit, offset);
    }

    public long countByKbId(String kbId) {
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM document WHERE kb_id = ?", Long.class, kbId);
        return count == null ? 0 : count;
    }

    /** Storage paths of all documents in a KB, collected before the KB row is deleted. */
    public List<String> findStoragePathsByKbId(String kbId) {
        return mysqlJdbcTemplate.query(
                "SELECT storage_path FROM document WHERE kb_id = ? AND storage_path IS NOT NULL",
                (rs, rowNum) -> rs.getString(1), kbId);
    }

    public List<DocumentRecord> findNonTerminal() {
        return mysqlJdbcTemplate.query(
                SELECT_COLUMNS + " WHERE status IN (?, ?, ?, ?)",
                this::mapRow, STATUS_PENDING, STATUS_PARSING, STATUS_CHUNKING, STATUS_EMBEDDING);
    }

    public int transitionStatus(String id, String expectedStatus, String newStatus) {
        return mysqlJdbcTemplate.update(
                "UPDATE document SET status = ?, error_message = NULL WHERE id = ? AND status = ?",
                newStatus, id, expectedStatus);
    }

    public int transitionStatusWithChunkCount(String id, String expectedStatus, String newStatus, long chunkCount) {
        return mysqlJdbcTemplate.update(
                "UPDATE document SET status = ?, chunk_count = ?, error_message = NULL WHERE id = ? AND status = ?",
                newStatus, chunkCount, id, expectedStatus);
    }

    public int markFailed(String id, String errorMessage) {
        return mysqlJdbcTemplate.update(
                "UPDATE document SET status = ?, error_message = ?, chunk_count = 0 WHERE id = ?",
                STATUS_FAILED, errorMessage, id);
    }

    public int deleteById(String id) {
        return mysqlJdbcTemplate.update("DELETE FROM document WHERE id = ?", id);
    }

    private DocumentRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        DocumentRecord row = new DocumentRecord();
        row.setId(rs.getString("id"));
        row.setKbId(rs.getString("kb_id"));
        row.setFilename(rs.getString("filename"));
        row.setMimeType(rs.getString("mime_type"));
        row.setSizeBytes(rs.getLong("size_bytes"));
        row.setStoragePath(rs.getString("storage_path"));
        row.setStatus(rs.getString("status"));
        row.setErrorMessage(rs.getString("error_message"));
        row.setChunkCount(rs.getLong("chunk_count"));
        Timestamp created = rs.getTimestamp("created_at");
        Timestamp updated = rs.getTimestamp("updated_at");
        row.setCreatedAt(created == null ? null : created.toLocalDateTime());
        row.setUpdatedAt(updated == null ? null : updated.toLocalDateTime());
        return row;
    }
}
