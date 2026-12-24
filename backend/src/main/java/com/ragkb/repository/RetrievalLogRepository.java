package com.ragkb.repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.ragkb.common.RetrievalMode;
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

    public void save(String kbId, RetrievalMode mode, String queryText,
                     long recallMs, long rerankMs, long ttftMs, long totalMs,
                     List<RetrievalResult> results) {
        mysqlTransactionTemplate.executeWithoutResult(status -> {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            mysqlJdbcTemplate.update(connection -> {
                PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO retrieval_log (kb_id, message_id, mode, query_text, "
                                + "recall_ms, rerank_ms, ttft_ms, total_ms) "
                                + "VALUES (?, NULL, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, kbId);
                ps.setString(2, mode.name());
                ps.setString(3, queryText);
                ps.setLong(4, recallMs);
                ps.setLong(5, rerankMs);
                ps.setLong(6, ttftMs);
                ps.setLong(7, totalMs);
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
}
