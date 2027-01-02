package com.ragkb.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.ragkb.common.NotFoundException;
import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.ConversationResponse;
import com.ragkb.dto.MessageFeedbackRequest;
import com.ragkb.dto.MessageResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.ChatMessageRepository;
import com.ragkb.repository.ChatSessionRepository;

/**
 * Conversation and message-feedback operations. Every method is scoped by the authenticated
 * userId: a session/message owned by another user (or a legacy session with user_id NULL)
 * is reported as 404 so its existence is not revealed. ADMIN has no bypass.
 */
@Service
public class ConversationService {

    private static final int MAX_PAGE_SIZE = 100;

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final AuditLogService auditLogService;

    public ConversationService(ChatSessionRepository chatSessionRepository,
                               ChatMessageRepository chatMessageRepository,
                               AuditLogService auditLogService) {
        this.chatSessionRepository = chatSessionRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.auditLogService = auditLogService;
    }

    public PageResponse<ConversationResponse> list(String userId, int page, int size) {
        String ownerId = requireUserId(userId);
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        long total = chatSessionRepository.countByUserId(ownerId);
        int offset = (page - 1) * size;
        List<ConversationResponse> items = chatSessionRepository.findAllByUserId(ownerId, size, offset);
        return new PageResponse<>(page, size, total, items);
    }

    public List<MessageResponse> messages(String userId, String sessionId) {
        String ownerId = requireUserId(userId);
        if (!chatSessionRepository.existsByIdAndUserId(sessionId, ownerId)) {
            throw new NotFoundException("Conversation not found: " + sessionId);
        }
        List<MessageResponse> messages = chatMessageRepository.findMessagesBySessionId(sessionId);
        List<String> messageIds = new ArrayList<>(messages.size());
        for (MessageResponse message : messages) {
            messageIds.add(message.getId());
        }
        Map<String, List<ChatCitation>> citationsByMessage =
                chatMessageRepository.findCitationsByMessageIds(messageIds);
        for (MessageResponse message : messages) {
            List<ChatCitation> citations = citationsByMessage.get(message.getId());
            message.setCitations(citations == null ? new ArrayList<>() : citations);
        }
        return messages;
    }

    public void delete(String userId, String sessionId) {
        String ownerId = requireUserId(userId);
        if (!chatSessionRepository.existsByIdAndUserId(sessionId, ownerId)) {
            throw new NotFoundException("Conversation not found: " + sessionId);
        }
        String title = chatSessionRepository.findTitleByIdAndUserId(sessionId, ownerId).orElse(null);
        chatSessionRepository.deleteById(sessionId);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("id", sessionId);
        before.put("title", title);
        auditLogService.record("CONVERSATION", sessionId, title, "DELETE", before, null);
    }

    public void rename(String userId, String sessionId, String title) {
        String ownerId = requireUserId(userId);
        if (!chatSessionRepository.existsByIdAndUserId(sessionId, ownerId)) {
            throw new NotFoundException("Conversation not found: " + sessionId);
        }
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalArgumentException("title must not be blank");
        }
        String trimmed = title.trim();
        if (trimmed.length() > 255) {
            throw new IllegalArgumentException("title must be at most 255 characters");
        }
        String oldTitle = chatSessionRepository.findTitleByIdAndUserId(sessionId, ownerId).orElse(null);
        chatSessionRepository.updateTitle(sessionId, trimmed);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("id", sessionId);
        before.put("title", oldTitle);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", sessionId);
        after.put("title", trimmed);
        auditLogService.record("CONVERSATION", sessionId, trimmed, "UPDATE", before, after);
    }

    /**
     * Records answer feedback (UP/DOWN) on a message in one of the current user's sessions;
     * overwrites any previous rating. Invalid rating -> 400, unknown/foreign message -> 404.
     */
    public void recordFeedback(String userId, String messageId, MessageFeedbackRequest request) {
        String ownerId = requireUserId(userId);
        String rating = request == null ? null : request.getRating();
        if (!"UP".equals(rating) && !"DOWN".equals(rating)) {
            throw new IllegalArgumentException("rating must be UP or DOWN");
        }
        List<String> rows = chatMessageRepository.findFeedbackRowsForUser(messageId, ownerId);
        if (rows.isEmpty()) {
            throw new NotFoundException("Message not found: " + messageId);
        }
        String previous = rows.get(0);
        int updated = chatMessageRepository.updateFeedback(messageId, rating);
        if (updated == 0) {
            throw new NotFoundException("Message not found: " + messageId);
        }
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("messageId", messageId);
        before.put("rating", previous);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("messageId", messageId);
        after.put("rating", rating);
        auditLogService.record("MESSAGE_FEEDBACK", messageId, null, "FEEDBACK", before, after);
    }

    private String requireUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId is required");
        }
        return userId;
    }
}
