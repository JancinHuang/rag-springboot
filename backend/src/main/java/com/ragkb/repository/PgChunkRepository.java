package com.ragkb.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.ragkb.dto.DocumentChunkResponse;
import com.ragkb.ingest.TextChunker;

/**
 * PostgreSQL rag_kb access for parent_chunk / child_chunk. Writes are parent-first inside one
 * PostgreSQL transaction per batch; embedding is left NULL in slice 2A.
 */
@Repository
public class PgChunkRepository {

    private final JdbcTemplate postgresJdbcTemplate;
    private final TransactionTemplate postgresTransactionTemplate;

    public PgChunkRepository(
            @Qualifier("postgresJdbcTemplate") JdbcTemplate postgresJdbcTemplate,
            @Qualifier("postgresTransactionTemplate") TransactionTemplate postgresTransactionTemplate) {
        this.postgresJdbcTemplate = postgresJdbcTemplate;
        this.postgresTransactionTemplate = postgresTransactionTemplate;
    }

    /**
     * Inserts one batch of parent chunks followed by their child chunks in a single PG transaction.
     */
    public int insertBatch(String kbId, String docId, List<TextChunker.ParentChunk> parents) {
        Integer insertedChildren = postgresTransactionTemplate.execute(status -> {
            List<Object[]> parentRows = new ArrayList<>();
            List<Object[]> childRows = new ArrayList<>();
            for (TextChunker.ParentChunk parent : parents) {
                String parentId = UUID.randomUUID().toString();
                parentRows.add(new Object[]{
                        parentId, kbId, docId, parent.getParentIndex(),
                        parent.getContent(), parent.getCharStart(), parent.getCharEnd()
                });
                for (TextChunker.ChildChunk child : parent.getChildren()) {
                    childRows.add(new Object[]{
                            UUID.randomUUID().toString(), parentId, kbId, docId,
                            child.getChunkIndex(), child.getContent(),
                            child.getCharStart(), child.getCharEnd()
                    });
                }
            }
            postgresJdbcTemplate.batchUpdate(
                    "INSERT INTO parent_chunk (id, kb_id, doc_id, parent_index, content, char_start, char_end) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    parentRows);
            if (!childRows.isEmpty()) {
                postgresJdbcTemplate.batchUpdate(
                        "INSERT INTO child_chunk (id, parent_id, kb_id, doc_id, chunk_index, content, "
                                + "char_start, char_end, embedding) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL)",
                        childRows);
            }
            return childRows.size();
        });
        return insertedChildren == null ? 0 : insertedChildren;
    }

    public long countChildrenByDocId(String docId) {
        Long count = postgresJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM child_chunk WHERE doc_id = ?", Long.class, docId);
        return count == null ? 0 : count;
    }

    public List<DocumentChunkResponse> findParentChunksWithChildCount(String docId) {
        return postgresJdbcTemplate.query(
                "SELECT p.id, p.parent_index, p.content, p.char_start, p.char_end, "
                        + "(SELECT COUNT(*) FROM child_chunk c WHERE c.parent_id = p.id) AS child_count "
                        + "FROM parent_chunk p WHERE p.doc_id = ? ORDER BY p.parent_index",
                this::mapParentRow, docId);
    }

    private DocumentChunkResponse mapParentRow(ResultSet rs, int rowNum) throws SQLException {
        DocumentChunkResponse row = new DocumentChunkResponse();
        row.setParentId(rs.getString("id"));
        row.setParentIndex(rs.getInt("parent_index"));
        row.setContent(rs.getString("content"));
        row.setCharStart((Integer) rs.getObject("char_start"));
        row.setCharEnd((Integer) rs.getObject("char_end"));
        row.setChildCount(rs.getLong("child_count"));
        return row;
    }
}
