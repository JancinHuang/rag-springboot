package com.ragkb.service;

import java.util.ArrayList;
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

@Service
public class ConversationService {

    private static final int MAX_PAGE_SIZE = 100;

    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;

    public ConversationService(ChatSessionRepository chatSessionRepository,
                               ChatMessageRepository chatMessageRepository) {
        this.chatSessionRepository = chatSessionRepository;
        this.chatMessageRepository = chatMessageRepository;
    }

    public PageResponse<ConversationResponse> list(int page, int size) {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        long total = chatSessionRepository.countAll();
        int offset = (page - 1) * size;
        List<ConversationResponse> items = chatSessionRepository.findAll(size, offset);
        return new PageResponse<>(page, size, total, items);
    }

    public List<MessageResponse> messages(String sessionId) {
        if (!chatSessionRepository.existsById(sessionId)) {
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

    public void delete(String sessionId) {
        if (!chatSessionRepository.existsById(sessionId)) {
            throw new NotFoundException("Conversation not found: " + sessionId);
        }
        chatSessionRepository.deleteById(sessionId);
    }

    public void rename(String sessionId, String title) {
        if (!chatSessionRepository.existsById(sessionId)) {
            throw new NotFoundException("Conversation not found: " + sessionId);
        }
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalArgumentException("title must not be blank");
        }
        String trimmed = title.trim();
        if (trimmed.length() > 255) {
            throw new IllegalArgumentException("title must be at most 255 characters");
        }
        chatSessionRepository.updateTitle(sessionId, trimmed);
    }

    /**
     * Records answer feedback (UP/DOWN) on a message; overwrites any previous rating.
     * Invalid rating -> 400, unknown messageId -> 404.
     */
    public void recordFeedback(String messageId, MessageFeedbackRequest request) {
        String rating = request == null ? null : request.getRating();
        if (!"UP".equals(rating) && !"DOWN".equals(rating)) {
            throw new IllegalArgumentException("rating must be UP or DOWN");
        }
        int updated = chatMessageRepository.updateFeedback(messageId, rating);
        if (updated == 0) {
            throw new NotFoundException("Message not found: " + messageId);
        }
    }
}
