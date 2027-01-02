package com.ragkb.repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.chat.LlmMessage;
import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.MessageResponse;

/**
 * MySQL rag_meta access for chat_message and message_citation.
 */
@Repository
public class ChatMessageRepository {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final JdbcTemplate mysqlJdbcTemplate;
    private final TransactionTemplate mysqlTransactionTemplate;

    public ChatMessageRepository(
            @Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate,
            @Qualifier("mysqlTransactionTemplate") TransactionTemplate mysqlTransactionTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
        this.mysqlTransactionTemplate = mysqlTransactionTemplate;
    }

    public int insert(String id, String sessionId, String role, String content, String mode) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO chat_message (id, session_id, role, content, mode) VALUES (?, ?, ?, ?, ?)",
                id, sessionId, role, content == null ? "" : content, mode);
    }

    /**
     * Sets (or overwrites) the UP/DOWN feedback of a message.
     * Returns the number of matched rows (MySQL reports matched rows by default).
     */
    public int updateFeedback(String messageId, String feedback) {
        return mysqlJdbcTemplate.update(
                "UPDATE chat_message SET feedback = ? WHERE id = ?", feedback, messageId);
    }

    /**
     * Returns the feedback column value(s) for a message owned by userId (join chat_session).
     * Empty list = message not found or belongs to another user (caller maps both to 404);
     * a single null element = message exists with no feedback yet.
     */
    public List<String> findFeedbackRowsForUser(String messageId, String userId) {
        return mysqlJdbcTemplate.query(
                "SELECT m.feedback FROM chat_message m "
                        + "JOIN chat_session s ON s.id = m.session_id "
                        + "WHERE m.id = ? AND s.user_id = ?",
                (rs, rowNum) -> rs.getString("feedback"), messageId, userId);
    }

    /**
     * Inserts the assistant message, its citations and refreshes chat_session.updated_at
     * in a single MySQL transaction.
     */
    public void insertAssistantWithCitations(String id, String sessionId, String content,
                                             String mode, List<ChatCitation> citations,
                                             String suggestedQuestionsJson) {
        mysqlTransactionTemplate.executeWithoutResult(status -> {
            mysqlJdbcTemplate.update(
                    "INSERT INTO chat_message (id, session_id, role, content, mode, suggested_questions) "
                            + "VALUES (?, ?, 'assistant', ?, ?, ?)",
                    id, sessionId, content == null ? "" : content, mode,
                    suggestedQuestionsJson == null || suggestedQuestionsJson.isBlank()
                            ? null : suggestedQuestionsJson);
            if (citations != null && !citations.isEmpty()) {
                List<Object[]> rows = new ArrayList<>(citations.size());
                for (ChatCitation citation : citations) {
                    rows.add(new Object[]{
                            id,
                            citation.getParentId(),
                            citation.getChunkIndex(),
                            citation.getDocId(),
                            citation.getRank(),
                            citation.getScore()
                    });
                }
                mysqlJdbcTemplate.batchUpdate(
                        "INSERT INTO message_citation (message_id, parent_id, chunk_index, doc_id, rank_no, score) "
                                + "VALUES (?, ?, ?, ?, ?, ?)",
                        rows);
            }
            mysqlJdbcTemplate.update(
                    "UPDATE chat_session SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = ?", sessionId);
        });
    }

    /**
     * Returns the most recent messages of a session (oldest first) for LLM history injection.
     */
    public List<LlmMessage> findRecentMessages(String sessionId, int limit) {
        if (limit <= 0) {
            return Collections.emptyList();
        }
        List<LlmMessage> messages = mysqlJdbcTemplate.query(
                "SELECT role, content FROM ("
                        + "SELECT role, content, created_at, id FROM chat_message "
                        + "WHERE session_id = ? ORDER BY created_at DESC, id DESC LIMIT ?"
                        + ") t ORDER BY created_at ASC, id ASC",
                (rs, rowNum) -> new LlmMessage(rs.getString("role"),
                        rs.getString("content") == null ? "" : rs.getString("content")),
                sessionId, limit);
        return messages;
    }

    public List<MessageResponse> findMessagesBySessionId(String sessionId) {
        return mysqlJdbcTemplate.query(
                "SELECT id, session_id, role, content, mode, feedback, suggested_questions, created_at "
                        + "FROM chat_message WHERE session_id = ? ORDER BY created_at ASC, id ASC",
                (rs, rowNum) -> {
                    MessageResponse row = new MessageResponse();
                    row.setId(rs.getString("id"));
                    row.setSessionId(rs.getString("session_id"));
                    row.setRole(rs.getString("role"));
                    row.setContent(rs.getString("content"));
                    row.setMode(rs.getString("mode"));
                    row.setFeedback(rs.getString("feedback"));
                    row.setSuggestedQuestions(parseStringList(rs.getString("suggested_questions")));
                    Timestamp created = rs.getTimestamp("created_at");
                    row.setCreatedAt(created == null ? null : created.toLocalDateTime());
                    return row;
                },
                sessionId);
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<String> values = OBJECT_MAPPER.readValue(json, STRING_LIST);
            return values == null ? new ArrayList<>() : values;
        } catch (Exception ex) {
            return new ArrayList<>();
        }
    }

    public Map<String, List<ChatCitation>> findCitationsByMessageIds(List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Collections.emptyMap();
        }
        String placeholders = String.join(", ", Collections.nCopies(messageIds.size(), "?"));
        String sql = "SELECT message_id, parent_id, chunk_index, doc_id, rank_no, score "
                + "FROM message_citation WHERE message_id IN (" + placeholders + ") "
                + "ORDER BY message_id ASC, rank_no ASC, id ASC";
        Map<String, List<ChatCitation>> result = new LinkedHashMap<>();
        mysqlJdbcTemplate.query(sql, rs -> {
            String messageId = rs.getString("message_id");
            result.computeIfAbsent(messageId, key -> new ArrayList<>())
                    .add(new ChatCitation(
                            rs.getString("parent_id"),
                            rs.getInt("chunk_index"),
                            rs.getString("doc_id"),
                            rs.getInt("rank_no"),
                            rs.getDouble("score")));
        }, messageIds.toArray());
        return result;
    }
}
