package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.context.SecurityContextHolder;

import com.ragkb.chat.CitationSelector;
import com.ragkb.chat.LlmClient;
import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.config.ChatProperties;
import com.ragkb.dto.ChatStreamRequest;
import com.ragkb.repository.ChatMessageRepository;
import com.ragkb.repository.ChatSessionRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.RetrievalLogRepository;

@ExtendWith(MockitoExtension.class)
class ChatServiceOwnershipTest {

    @Mock
    private KnowledgeBaseRepository knowledgeBaseRepository;
    @Mock
    private ChatSessionRepository chatSessionRepository;
    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private RetrievalService retrievalService;
    @Mock
    private RetrievalLogRepository retrievalLogRepository;
    @Mock
    private LlmClient llmClient;
    @Mock
    private CitationSelector citationSelector;
    @Mock
    private ThreadPoolTaskExecutor chatExecutor;

    private ChatService chatService;

    @BeforeEach
    void setUp() {
        chatService = new ChatService(knowledgeBaseRepository, chatSessionRepository, chatMessageRepository,
                retrievalService, retrievalLogRepository, llmClient, citationSelector, new ChatProperties(),
                chatExecutor);
        lenient().when(knowledgeBaseRepository.existsById("kb1")).thenReturn(true);
    }

    private ChatStreamRequest request(String sessionId) {
        ChatStreamRequest request = new ChatStreamRequest();
        request.setKbId("kb1");
        request.setQuestion("hello");
        request.setMode(RetrievalMode.HYBRID_RRF);
        request.setSessionId(sessionId);
        return request;
    }

    @Test
    void foreignOrUnknownSessionIsRejectedSynchronouslyBeforeScheduling() {
        when(chatSessionRepository.findKbIdByIdAndUserId("s-other", "u1")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> chatService.stream(request("s-other"), "u1"));
        verify(chatExecutor, never()).execute(any(Runnable.class));
    }

    @Test
    void sessionBoundToAnotherKnowledgeBaseIsRejected() {
        when(chatSessionRepository.findKbIdByIdAndUserId("s1", "u1")).thenReturn(Optional.of("kb-other"));

        assertThrows(NotFoundException.class, () -> chatService.stream(request("s1"), "u1"));
        verify(chatExecutor, never()).execute(any(Runnable.class));
    }

    @Test
    void newSessionIsPersistedWithCurrentUserIdWithoutReadingSecurityContext() {
        SecurityContextHolder.clearContext();
        ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);

        chatService.stream(request(null), "u1");
        verify(chatExecutor).execute(taskCaptor.capture());
        taskCaptor.getValue().run();

        ArgumentCaptor<String> sessionIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatSessionRepository).insert(sessionIdCaptor.capture(), eq("kb1"), eq("hello"), eq("u1"));
        verify(chatMessageRepository).insert(anyString(), eq(sessionIdCaptor.getValue()), eq("user"),
                eq("hello"), eq("HYBRID_RRF"));
        // LLM is unconfigured in this test, so retrieval must not run and an error event is sent.
        verify(retrievalService, never()).searchRetrievalOnly(any());
    }

    @Test
    void blankUserIdIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> chatService.stream(request(null), " "));
        verify(chatExecutor, never()).execute(any(Runnable.class));
    }
}
