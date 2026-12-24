package com.ragkb.repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.ragkb.chat.LlmMessage;
import com.ragkb.dto.ChatCitation;

/**
 * MySQL rag_meta access for chat_message and message_citation.
 */
@Repository
public class ChatMessageRepository {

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
     * Inserts the assistant message, its citations and refreshes chat_session.updated_at
     * in a single MySQL transaction.
     */
    public void insertAssistantWithCitations(String id, String sessionId, String content,
                                             String mode, List<ChatCitation> citations) {
        mysqlTransactionTemplate.executeWithoutResult(status -> {
            mysqlJdbcTemplate.update(
                    "INSERT INTO chat_message (id, session_id, role, content, mode) VALUES (?, ?, 'assistant', ?, ?)",
                    id, sessionId, content == null ? "" : content, mode);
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
}
