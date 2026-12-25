package com.ragkb.repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.DashboardOverviewResponse.ModeCount;
import com.ragkb.dto.DashboardOverviewResponse.RecentConversation;

/**
 * Read-only aggregate queries over MySQL rag_meta for the admin dashboard.
 */
@Repository
public class DashboardRepository {

    private final JdbcTemplate mysqlJdbcTemplate;

    public DashboardRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public long countKnowledgeBases() {
        return count("SELECT COUNT(*) FROM knowledge_base");
    }

    public long countDocuments() {
        return count("SELECT COUNT(*) FROM document");
    }

    public long countDocumentsByStatus(String status) {
        return count("SELECT COUNT(*) FROM document WHERE status = ?", status);
    }

    public long countDocumentsProcessing() {
        return count("SELECT COUNT(*) FROM document WHERE status NOT IN ('READY', 'FAILED')");
    }

    public long countConversations() {
        return count("SELECT COUNT(*) FROM chat_session");
    }

    public long countMessages() {
        return count("SELECT COUNT(*) FROM chat_message");
    }

    public long countMessagesByRole(String role) {
        return count("SELECT COUNT(*) FROM chat_message WHERE role = ?", role);
    }

    public long countFeedback(String rating) {
        return count("SELECT COUNT(*) FROM chat_message WHERE feedback = ?", rating);
    }

    public long countRetrievalLogs() {
        return count("SELECT COUNT(*) FROM retrieval_log");
    }

    public long countChatRetrievalLogs() {
        return count("SELECT COUNT(*) FROM retrieval_log WHERE message_id IS NOT NULL");
    }

    /** Returns {avgRecallMs, avgRerankMs, avgTtftMs, avgTotalMs}. */
    public double[] averageTimings() {
        return mysqlJdbcTemplate.queryForObject(
                "SELECT COALESCE(AVG(recall_ms), 0) AS recall, COALESCE(AVG(rerank_ms), 0) AS rerank, "
                        + "COALESCE(AVG(ttft_ms), 0) AS ttft, COALESCE(AVG(total_ms), 0) AS total "
                        + "FROM retrieval_log",
                (rs, rowNum) -> new double[]{
                        rs.getDouble("recall"),
                        rs.getDouble("rerank"),
                        rs.getDouble("ttft"),
                        rs.getDouble("total")
                });
    }

    /** Nearest-rank P95 of total_ms (0 when there are no logs). */
    public long p95TotalMs() {
        long total = countRetrievalLogs();
        if (total == 0) {
            return 0;
        }
        long offset = Math.max(0, (long) Math.ceil(total * 0.95) - 1);
        List<Long> rows = mysqlJdbcTemplate.query(
                "SELECT total_ms FROM retrieval_log ORDER BY total_ms ASC, id ASC LIMIT 1 OFFSET ?",
                (rs, rowNum) -> rs.getLong(1), offset);
        return rows.isEmpty() ? 0 : rows.get(0);
    }

    public List<ModeCount> countRetrievalByMode() {
        return mysqlJdbcTemplate.query(
                "SELECT mode, COUNT(*) AS c FROM retrieval_log GROUP BY mode ORDER BY c DESC, mode ASC",
                (rs, rowNum) -> new ModeCount(rs.getString("mode"), rs.getLong("c")));
    }

    public Map<LocalDate, Long> countMessagesByDay(LocalDate fromDate) {
        return countByDay("SELECT DATE(created_at) AS d, COUNT(*) AS c FROM chat_message "
                + "WHERE created_at >= ? GROUP BY DATE(created_at)", fromDate);
    }

    public Map<LocalDate, Long> countRetrievalsByDay(LocalDate fromDate) {
        return countByDay("SELECT DATE(created_at) AS d, COUNT(*) AS c FROM retrieval_log "
                + "WHERE created_at >= ? GROUP BY DATE(created_at)", fromDate);
    }

    private Map<LocalDate, Long> countByDay(String sql, LocalDate fromDate) {
        Map<LocalDate, Long> result = new LinkedHashMap<>();
        mysqlJdbcTemplate.query(sql, rs -> {
            java.sql.Date date = rs.getDate("d");
            if (date != null) {
                result.put(date.toLocalDate(), rs.getLong("c"));
            }
        }, Timestamp.valueOf(fromDate.atStartOfDay()));
        return result;
    }

    public List<RecentConversation> findRecentConversations(int limit) {
        return mysqlJdbcTemplate.query(
                "SELECT s.id, s.title, kb.name AS kb_name, s.updated_at "
                        + "FROM chat_session s LEFT JOIN knowledge_base kb ON kb.id = s.kb_id "
                        + "ORDER BY s.updated_at DESC, s.id DESC LIMIT ?",
                (rs, rowNum) -> {
                    Timestamp updated = rs.getTimestamp("updated_at");
                    LocalDateTime updatedAt = updated == null ? null : updated.toLocalDateTime();
                    return new RecentConversation(
                            rs.getString("id"), rs.getString("title"),
                            rs.getString("kb_name"), updatedAt);
                },
                limit);
    }

    private long count(String sql, Object... args) {
        Long value = mysqlJdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }
}
