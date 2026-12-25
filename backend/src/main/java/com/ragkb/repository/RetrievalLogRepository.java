package com.ragkb.repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.ragkb.common.RetrievalMode;
import com.ragkb.dto.PageResponse;
import com.ragkb.dto.RetrievalLogDetail;
import com.ragkb.dto.RetrievalLogItemResponse;
import com.ragkb.dto.RetrievalLogSummary;
import com.ragkb.dto.RetrievalResult;

/**
 * Persists retrieval telemetry: one retrieval_log row plus one retrieval_log_item row per
 * returned result, in a single MySQL transaction.
 */
@Repository
public class RetrievalLogRepository {

    private final JdbcTemplate mysqlJdbcTemplate;
    private final TransactionTemplate mysqlTransactionTemplate;

    public RetrievalLogRepository(
            @Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate,
            @Qualifier("mysqlTransactionTemplate") TransactionTemplate mysqlTransactionTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
        this.mysqlTransactionTemplate = mysqlTransactionTemplate;
    }

    public void save(String kbId, String messageId, RetrievalMode mode, String queryText,
                     long recallMs, long rerankMs, long ttftMs, long totalMs,
                     List<RetrievalResult> results) {        mysqlTransactionTemplate.executeWithoutResult(status -> {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            mysqlJdbcTemplate.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO retrieval_log (kb_id, message_id, mode, query_text, "
                                + "recall_ms, rerank_ms, ttft_ms, total_ms) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, kbId);
                if (messageId == null) {
                    ps.setNull(2, java.sql.Types.VARCHAR);
                } else {
                    ps.setString(2, messageId);
                }
                ps.setString(3, mode.name());
                ps.setString(4, queryText);
                ps.setLong(5, recallMs);
                ps.setLong(6, rerankMs);
                ps.setLong(7, ttftMs);
                ps.setLong(8, totalMs);
                return ps;
            }, keyHolder);
            Number key = keyHolder.getKey();
            if (key == null) {
                throw new IllegalStateException("Failed to obtain generated retrieval_log id");
            }
            long logId = key.longValue();

            if (results == null || results.isEmpty()) {
                return;
            }
            List<Object[]> rows = new ArrayList<>(results.size());
            for (RetrievalResult result : results) {
                rows.add(new Object[]{
                        logId,
                        result.getParentId(),
                        result.getChunkIndex(),
                        result.getDocId(),
                        result.getRank(),
                        result.getScore()
                });
            }
            mysqlJdbcTemplate.batchUpdate(
                    "INSERT INTO retrieval_log_item (log_id, parent_id, chunk_index, doc_id, rank_no, score) "
                            + "VALUES (?, ?, ?, ?, ?, ?)",
                    rows);
        });
    }

    private static final String SUMMARY_SELECT =
            "SELECT l.id, l.kb_id, kb.name AS kb_name, l.message_id, m.session_id, l.mode, l.query_text, "
                    + "l.recall_ms, l.rerank_ms, l.ttft_ms, l.total_ms, l.created_at, "
                    + "(SELECT COUNT(*) FROM retrieval_log_item i WHERE i.log_id = l.id) AS result_count "
                    + "FROM retrieval_log l "
                    + "LEFT JOIN knowledge_base kb ON kb.id = l.kb_id "
                    + "LEFT JOIN chat_message m ON m.id = l.message_id ";

    /**
     * Paginated retrieval log list (newest first) with optional mode / kbId / query keyword filters.
     */
    public PageResponse<RetrievalLogSummary> findPage(int page, int size, RetrievalMode mode,
                                                      String kbId, String keyword) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (mode != null) {
            where.append(" AND l.mode = ?");
            params.add(mode.name());
        }
        if (kbId != null) {
            where.append(" AND l.kb_id = ?");
            params.add(kbId);
        }
        if (keyword != null) {
            where.append(" AND l.query_text LIKE ?");
            params.add("%" + keyword + "%");
        }
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM retrieval_log l" + where, Long.class, params.toArray());
        long total = count == null ? 0 : count;

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((page - 1) * size);
        List<RetrievalLogSummary> items = mysqlJdbcTemplate.query(
                SUMMARY_SELECT + where + " ORDER BY l.created_at DESC, l.id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    RetrievalLogSummary row = new RetrievalLogSummary();
                    mapSummary(rs, row);
                    return row;
                },
                pageParams.toArray());
        return new PageResponse<>(page, size, total, items);
    }

    /**
     * One retrieval log with its ranked items (filename resolved from document; parent content
     * is filled later from PostgreSQL by the service).
     */
    public Optional<RetrievalLogDetail> findDetailById(long id) {
        List<RetrievalLogDetail> rows = mysqlJdbcTemplate.query(
                SUMMARY_SELECT + " WHERE l.id = ?",
                (rs, rowNum) -> {
                    RetrievalLogDetail row = new RetrievalLogDetail();
                    mapSummary(rs, row);
                    return row;
                },
                id);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        RetrievalLogDetail detail = rows.get(0);
        detail.setItems(findItemsByLogId(id));
        return Optional.of(detail);
    }

    private List<RetrievalLogItemResponse> findItemsByLogId(long logId) {
        return mysqlJdbcTemplate.query(
                "SELECT i.rank_no, i.parent_id, i.chunk_index, i.doc_id, i.score, d.filename "
                        + "FROM retrieval_log_item i "
                        + "LEFT JOIN document d ON d.id = i.doc_id "
                        + "WHERE i.log_id = ? ORDER BY i.rank_no ASC, i.id ASC",
                (rs, rowNum) -> {
                    RetrievalLogItemResponse item = new RetrievalLogItemResponse();
                    item.setRank(rs.getInt("rank_no"));
                    item.setParentId(rs.getString("parent_id"));
                    item.setChunkIndex(rs.getInt("chunk_index"));
                    item.setDocId(rs.getString("doc_id"));
                    item.setFilename(rs.getString("filename"));
                    item.setScore(rs.getDouble("score"));
                    return item;
                },
                logId);
    }

    private void mapSummary(ResultSet rs, RetrievalLogSummary row) throws SQLException {
        row.setId(rs.getLong("id"));
        row.setKbId(rs.getString("kb_id"));
        row.setKbName(rs.getString("kb_name"));
        row.setMessageId(rs.getString("message_id"));
        row.setSessionId(rs.getString("session_id"));
        row.setMode(rs.getString("mode"));
        row.setQueryText(rs.getString("query_text"));
        row.setRecallMs(rs.getLong("recall_ms"));
        row.setRerankMs(rs.getLong("rerank_ms"));
        row.setTtftMs(rs.getLong("ttft_ms"));
        row.setTotalMs(rs.getLong("total_ms"));
        row.setResultCount(rs.getInt("result_count"));
        Timestamp created = rs.getTimestamp("created_at");
        row.setCreatedAt(created == null ? null : created.toLocalDateTime());
    }
}
