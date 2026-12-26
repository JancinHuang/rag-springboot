package com.ragkb.repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.FeedbackRecordResponse;
import com.ragkb.dto.PageResponse;

/**
 * MySQL rag_meta queries for admin feedback review (chat_message.feedback + context).
 */
@Repository
public class FeedbackRepository {

    private static final String SELECT_COLUMNS =
            "SELECT m.id, m.session_id, s.title AS session_title, s.kb_id, kb.name AS kb_name, "
                    + "m.content AS answer, m.mode, m.feedback, m.created_at, "
                    + "(SELECT u.content FROM chat_message u "
                    + " WHERE u.session_id = m.session_id AND u.role = 'user' "
                    + "   AND (u.created_at < m.created_at OR (u.created_at = m.created_at AND u.id < m.id)) "
                    + " ORDER BY u.created_at DESC, u.id DESC LIMIT 1) AS question "
                    + "FROM chat_message m "
                    + "JOIN chat_session s ON s.id = m.session_id "
                    + "LEFT JOIN knowledge_base kb ON kb.id = s.kb_id ";

    private final JdbcTemplate mysqlJdbcTemplate;

    public FeedbackRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public PageResponse<FeedbackRecordResponse> findPage(int page, int size, String rating) {
        StringBuilder where = new StringBuilder("WHERE m.feedback IS NOT NULL");
        List<Object> params = new ArrayList<>();
        if (rating != null) {
            where.append(" AND m.feedback = ?");
            params.add(rating);
        }
        Long totalValue = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_message m " + where, Long.class, params.toArray());
        long total = totalValue == null ? 0 : totalValue;

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((page - 1) * size);
        List<FeedbackRecordResponse> items = mysqlJdbcTemplate.query(
                SELECT_COLUMNS + where + " ORDER BY m.created_at DESC, m.id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    FeedbackRecordResponse row = new FeedbackRecordResponse();
                    row.setMessageId(rs.getString("id"));
                    row.setSessionId(rs.getString("session_id"));
                    row.setSessionTitle(rs.getString("session_title"));
                    row.setKbId(rs.getString("kb_id"));
                    row.setKbName(rs.getString("kb_name"));
                    row.setQuestion(rs.getString("question"));
                    row.setAnswer(rs.getString("answer"));
                    row.setMode(rs.getString("mode"));
                    row.setRating(rs.getString("feedback"));
                    Timestamp created = rs.getTimestamp("created_at");
                    row.setCreatedAt(created == null ? null : created.toLocalDateTime());
                    return row;
                },
                pageParams.toArray());
        return new PageResponse<>(page, size, total, items);
    }
}
