package com.ragkb.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.pgvector.PGvector;
import com.ragkb.dto.ChildChunkIndexRow;
import com.ragkb.dto.DocumentChunkResponse;
import com.ragkb.dto.ParentChunkContent;
import com.ragkb.ingest.TextChunker;
import com.ragkb.retrieval.RetrievalCandidate;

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

    public long countUnembeddedChildren(String docId) {
        Long count = postgresJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM child_chunk WHERE doc_id = ? AND embedding IS NULL", Long.class, docId);
        return count == null ? 0 : count;
    }

    public List<ChildChunkRef> findUnembeddedChildren(String docId, int limit) {
        return postgresJdbcTemplate.query(
                "SELECT id, content FROM child_chunk WHERE doc_id = ? AND embedding IS NULL "
                        + "ORDER BY parent_id, chunk_index LIMIT ?",
                (rs, rowNum) -> new ChildChunkRef(rs.getString("id"), rs.getString("content")),
                docId, limit);
    }

    /**
     * Writes embeddings for the given child chunks inside one PostgreSQL transaction.
     * Only rows whose embedding is still NULL are updated (idempotent, never overwrites).
     */
    public void updateEmbeddings(List<String> childIds, List<float[]> vectors) {
        postgresTransactionTemplate.executeWithoutResult(status -> {
            List<Object[]> rows = new ArrayList<>(childIds.size());
            for (int i = 0; i < childIds.size(); i++) {
                rows.add(new Object[]{new PGvector(vectors.get(i)), childIds.get(i)});
            }
            postgresJdbcTemplate.batchUpdate(
                    "UPDATE child_chunk SET embedding = ? WHERE id = ? AND embedding IS NULL", rows);
        });
    }

    public List<ChildChunkIndexRow> findChildChunksForIndex(String docId) {
        return postgresJdbcTemplate.query(
                "SELECT id, kb_id, doc_id, parent_id, chunk_index, content "
                        + "FROM child_chunk WHERE doc_id = ? ORDER BY parent_id, chunk_index",
                (rs, rowNum) -> {
                    ChildChunkIndexRow row = new ChildChunkIndexRow();
                    row.setId(rs.getString("id"));
                    row.setKbId(rs.getString("kb_id"));
                    row.setDocId(rs.getString("doc_id"));
                    row.setParentId(rs.getString("parent_id"));
                    row.setChunkIndex(rs.getInt("chunk_index"));
                    row.setContent(rs.getString("content"));
                    return row;
                },
                docId);
    }

    /**
     * VECTOR retrieval: cosine similarity (1 - cosine distance) over child embeddings in one KB.
     * Ordered by ascending cosine distance (most similar first).
     */
    public List<RetrievalCandidate> searchByVector(String kbId, float[] queryVector, int topK) {
        PGvector vector = new PGvector(queryVector);
        return postgresJdbcTemplate.query(
                "SELECT c.id AS child_id, c.parent_id, c.chunk_index, c.doc_id, "
                        + "p.content AS parent_content, c.content AS child_content, "
                        + "1 - (c.embedding <=> ?) AS score "
                        + "FROM child_chunk c JOIN parent_chunk p ON p.id = c.parent_id "
                        + "WHERE c.kb_id = ? AND c.embedding IS NOT NULL "
                        + "ORDER BY c.embedding <=> ? LIMIT ?",
                (rs, rowNum) -> new RetrievalCandidate(
                        rs.getString("child_id"),
                        rs.getString("parent_id"),
                        rs.getInt("chunk_index"),
                        rs.getString("doc_id"),
                        rs.getString("parent_content"),
                        rs.getString("child_content"),
                        rs.getDouble("score"),
                        "VECTOR"),
                vector, kbId, vector, topK);
    }

    /**
     * Batch lookup of child candidates by child id, used to resolve docId / parent content for BM25 hits.
     */
    public Map<String, RetrievalCandidate> findCandidatesByChildIds(List<String> childIds) {
        if (childIds == null || childIds.isEmpty()) {
            return Collections.emptyMap();
        }
        String placeholders = String.join(", ", Collections.nCopies(childIds.size(), "?"));
        String sql = "SELECT c.id AS child_id, c.parent_id, c.chunk_index, c.doc_id, "
                + "p.content AS parent_content, c.content AS child_content "
                + "FROM child_chunk c JOIN parent_chunk p ON p.id = c.parent_id "
                + "WHERE c.id IN (" + placeholders + ")";
        Map<String, RetrievalCandidate> result = new LinkedHashMap<>();
        postgresJdbcTemplate.query(sql, rs -> {
            String childId = rs.getString("child_id");
            result.put(childId, new RetrievalCandidate(
                    childId,
                    rs.getString("parent_id"),
                    rs.getInt("chunk_index"),
                    rs.getString("doc_id"),
                    rs.getString("parent_content"),
                    rs.getString("child_content"),
                    0.0,
                    "BM25"));
        }, childIds.toArray());
        return result;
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

    public static class ChildChunkRef {
        private final String id;
        private final String content;

        public ChildChunkRef(String id, String content) {
            this.id = id;
            this.content = content;
        }

        public String getId() {
            return id;
        }

        public String getContent() {
            return content;
        }
    }

    /**
     * Batch lookup of parent chunk ordinal and full text by parent id (for retrieval log detail).
     */
    public Map<String, ParentChunkContent> findParentContentsByIds(List<String> parentIds) {
        if (parentIds == null || parentIds.isEmpty()) {
            return Collections.emptyMap();
        }
        String placeholders = String.join(", ", Collections.nCopies(parentIds.size(), "?"));
        Map<String, ParentChunkContent> result = new LinkedHashMap<>();
        postgresJdbcTemplate.query(
                "SELECT id, parent_index, content FROM parent_chunk WHERE id IN (" + placeholders + ")",
                rs -> {
                    result.put(rs.getString("id"), new ParentChunkContent(
                            rs.getInt("parent_index"), rs.getString("content")));
                },
                parentIds.toArray());
        return result;
    }
}
