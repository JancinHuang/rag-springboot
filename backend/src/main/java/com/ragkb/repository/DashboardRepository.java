package com.ragkb.repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.DashboardOverviewResponse.ModeCount;
import com.ragkb.dto.DashboardOverviewResponse.RoleCount;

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

    public long countUsers() {
        return count("SELECT COUNT(*) FROM `user`");
    }

    /**
     * Distinct users with a session created in the window or a message created in the window.
     * Legacy sessions with user_id NULL are ignored.
     */
    public long countActiveUsers(LocalDate fromDate) {
        Timestamp from = Timestamp.valueOf(fromDate.atStartOfDay());
        Long value = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT s.user_id) FROM chat_session s "
                        + "WHERE s.user_id IS NOT NULL AND (s.created_at >= ? OR EXISTS ("
                        + "SELECT 1 FROM chat_message m WHERE m.session_id = s.id AND m.created_at >= ?))",
                Long.class, from, from);
        return value == null ? 0 : value;
    }

    public List<RoleCount> countUsersByRole() {
        return mysqlJdbcTemplate.query(
                "SELECT role, COUNT(*) AS c FROM `user` GROUP BY role ORDER BY role ASC",
                (rs, rowNum) -> new RoleCount(rs.getString("role"), rs.getLong("c")));
    }

    public Map<LocalDate, Long> countUsersByDay(LocalDate fromDate) {
        return countByDay("SELECT DATE(created_at) AS d, COUNT(*) AS c FROM `user` "
                + "WHERE created_at >= ? GROUP BY DATE(created_at)", fromDate);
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

    private long count(String sql, Object... args) {
        Long value = mysqlJdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }
}
