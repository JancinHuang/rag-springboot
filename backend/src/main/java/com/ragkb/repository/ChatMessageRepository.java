package com.ragkb.repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.chat.LlmMessage;
import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.MessageResponse;
import com.ragkb.entity.ChatMessageEntity;
import com.ragkb.entity.MessageCitationEntity;
import com.ragkb.mapper.ChatMessageMapper;
import com.ragkb.mapper.ChatSessionMapper;
import com.ragkb.mapper.MessageCitationMapper;

/**
 * MySQL rag_meta access for chat_message and message_citation.
 *
 * Migrated to MyBatis-Plus: inserts, feedback update, ordered message list and citation lookup
 * use BaseMapper + LambdaQueryWrapper; the feedback ownership JOIN and the recent-history
 * subquery stay as annotated SQL on ChatMessageMapper. The assistant-turn transaction still
 * uses the existing mysqlTransactionTemplate (MyBatis-Spring joins the Spring transaction),
 * inserting citations one by one via MessageCitationMapper and touching chat_session.updated_at
 * through ChatSessionMapper.touch.
 */
@Repository
public class ChatMessageRepository {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final ChatMessageMapper chatMessageMapper;
    private final MessageCitationMapper messageCitationMapper;
    private final ChatSessionMapper chatSessionMapper;
    private final TransactionTemplate mysqlTransactionTemplate;

    public ChatMessageRepository(
            ChatMessageMapper chatMessageMapper,
            MessageCitationMapper messageCitationMapper,
            ChatSessionMapper chatSessionMapper,
            @Qualifier("mysqlTransactionTemplate") TransactionTemplate mysqlTransactionTemplate) {
        this.chatMessageMapper = chatMessageMapper;
        this.messageCitationMapper = messageCitationMapper;
        this.chatSessionMapper = chatSessionMapper;
        this.mysqlTransactionTemplate = mysqlTransactionTemplate;
    }

    public int insert(String id, String sessionId, String role, String content, String mode) {
        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setId(id);
        entity.setSessionId(sessionId);
        entity.setRole(role);
        entity.setContent(content == null ? "" : content);
        entity.setMode(mode);
        return chatMessageMapper.insert(entity);
    }

    /** Deletes a single message (used to roll back a failed chat turn's user message). */
    public int deleteById(String id) {
        return chatMessageMapper.deleteById(id);
    }

    /**
     * Sets (or overwrites) the UP/DOWN feedback of a message.
     * Returns the number of matched rows (MySQL reports matched rows by default).
     */
    public int updateFeedback(String messageId, String feedback) {
        return chatMessageMapper.update(null, new LambdaUpdateWrapper<ChatMessageEntity>()
                .set(ChatMessageEntity::getFeedback, feedback)
                .eq(ChatMessageEntity::getId, messageId));
    }

    /**
     * Returns the feedback column value(s) for a message owned by userId (join chat_session).
     * Empty list = message not found or belongs to another user (caller maps both to 404);
     * a single null element = message exists with no feedback yet.
     */
    public List<String> findFeedbackRowsForUser(String messageId, String userId) {
        List<ChatMessageEntity> rows = chatMessageMapper.selectFeedbackRowsForUser(messageId, userId);
        if (rows.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.singletonList(rows.get(0).getFeedback());
    }

    /**
     * Inserts the assistant message, its citations and refreshes chat_session.updated_at
     * in a single MySQL transaction.
     */
    public void insertAssistantWithCitations(String id, String sessionId, String content,
                                             String mode, List<ChatCitation> citations,
                                             String suggestedQuestionsJson) {
        mysqlTransactionTemplate.executeWithoutResult(status -> {
            ChatMessageEntity assistant = new ChatMessageEntity();
            assistant.setId(id);
            assistant.setSessionId(sessionId);
            assistant.setRole("assistant");
            assistant.setContent(content == null ? "" : content);
            assistant.setMode(mode);
            assistant.setSuggestedQuestions(suggestedQuestionsJson == null || suggestedQuestionsJson.isBlank()
                    ? null : suggestedQuestionsJson);
            chatMessageMapper.insert(assistant);

            if (citations != null && !citations.isEmpty()) {
                for (ChatCitation citation : citations) {
                    MessageCitationEntity row = new MessageCitationEntity();
                    row.setMessageId(id);
                    row.setParentId(citation.getParentId());
                    row.setChunkIndex(citation.getChunkIndex());
                    row.setDocId(citation.getDocId());
                    row.setRankNo(citation.getRank());
                    row.setScore(citation.getScore());
                    messageCitationMapper.insert(row);
                }
            }
            chatSessionMapper.touch(sessionId);
        });
    }

    /**
     * Returns the most recent messages of a session (oldest first) for LLM history injection.
     */
    public List<LlmMessage> findRecentMessages(String sessionId, int limit) {
        if (limit <= 0) {
            return Collections.emptyList();
        }
        List<ChatMessageEntity> rows = chatMessageMapper.selectRecentMessages(sessionId, limit);
        List<LlmMessage> messages = new ArrayList<>(rows.size());
        for (ChatMessageEntity row : rows) {
            messages.add(new LlmMessage(row.getRole(), row.getContent() == null ? "" : row.getContent()));
        }
        return messages;
    }

    public List<MessageResponse> findMessagesBySessionId(String sessionId) {
        List<ChatMessageEntity> rows = chatMessageMapper.selectList(new LambdaQueryWrapper<ChatMessageEntity>()
                .eq(ChatMessageEntity::getSessionId, sessionId)
                .orderByAsc(ChatMessageEntity::getCreatedAt)
                .orderByAsc(ChatMessageEntity::getId));
        List<MessageResponse> messages = new ArrayList<>(rows.size());
        for (ChatMessageEntity entity : rows) {
            MessageResponse row = new MessageResponse();
            row.setId(entity.getId());
            row.setSessionId(entity.getSessionId());
            row.setRole(entity.getRole());
            row.setContent(entity.getContent());
            row.setMode(entity.getMode());
            row.setFeedback(entity.getFeedback());
            row.setSuggestedQuestions(parseStringList(entity.getSuggestedQuestions()));
            row.setCreatedAt(entity.getCreatedAt());
            messages.add(row);
        }
        return messages;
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
        List<MessageCitationEntity> rows = messageCitationMapper.selectList(
                new LambdaQueryWrapper<MessageCitationEntity>()
                        .in(MessageCitationEntity::getMessageId, messageIds)
                        .orderByAsc(MessageCitationEntity::getMessageId)
                        .orderByAsc(MessageCitationEntity::getRankNo)
                        .orderByAsc(MessageCitationEntity::getId));
        Map<String, List<ChatCitation>> result = new LinkedHashMap<>();
        for (MessageCitationEntity row : rows) {
            result.computeIfAbsent(row.getMessageId(), key -> new ArrayList<>())
                    .add(new ChatCitation(
                            row.getParentId(),
                            row.getChunkIndex(),
                            row.getDocId(),
                            row.getRankNo(),
                            row.getScore()));
        }
        return result;
    }
}
