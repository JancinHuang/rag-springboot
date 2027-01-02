package com.ragkb.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.ragkb.chat.CitationSelector;
import com.ragkb.chat.LlmClient;
import com.ragkb.chat.LlmException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.config.ChatProperties;
import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.ChatStreamRequest;
import com.ragkb.dto.RetrievalResponse;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.dto.RetrievalTelemetry;
import com.ragkb.repository.ChatMessageRepository;
import com.ragkb.repository.ChatSessionRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.RetrievalLogRepository;

/**
 * Verifies the "failed turns leave no records" semantics of ChatService.runStream:
 * no assistant message is written, the user message persisted by the failed request is deleted
 * (or the newly created session is deleted so the FK cascades it), retrieval_log is never
 * written on failure, and the success path still persists assistant + citations + telemetry.
 */
@ExtendWith(MockitoExtension.class)
class ChatServiceFailureTest {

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

    private Runnable captureTask(ChatStreamRequest request, String userId) {
        chatService.stream(request, userId);
        ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(chatExecutor).execute(taskCaptor.capture());
        return taskCaptor.getValue();
    }

    private static RetrievalResponse retrievalResponse() {
        RetrievalResult result = new RetrievalResult();
        result.setParentId("p1");
        result.setChunkIndex(0);
        result.setDocId("d1");
        result.setContent("content");
        result.setScore(0.9);
        result.setRank(1);
        result.setSource("BM25");
        RetrievalResponse response = new RetrievalResponse();
        response.setMode(RetrievalMode.HYBRID_RRF);
        response.setQuery("hello");
        response.setResults(new ArrayList<>(List.of(result)));
        response.setTelemetry(new RetrievalTelemetry(10, 20, 0, 30));
        return response;
    }

    private void verifyNoAssistantAndNoTelemetry() {
        verify(chatMessageRepository, never()).insertAssistantWithCitations(anyString(), anyString(), anyString(),
                anyString(), anyList(), any());
        verify(retrievalLogRepository, never()).save(anyString(), anyString(), any(), anyString(),
                anyLong(), anyLong(), anyLong(), anyLong(), anyList());
    }

    @Test
    void llmNotConfiguredOnNewSessionDeletesSessionAndWritesNoAssistant() {
        when(llmClient.isConfigured()).thenReturn(false);

        captureTask(request(null), "u1").run();

        ArgumentCaptor<String> sessionIdCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userMessageIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatSessionRepository).insert(sessionIdCaptor.capture(), eq("kb1"), eq("hello"), eq("u1"));
        verify(chatMessageRepository).insert(userMessageIdCaptor.capture(), eq(sessionIdCaptor.getValue()),
                eq("user"), eq("hello"), eq("HYBRID_RRF"));
        verify(chatSessionRepository).deleteById(sessionIdCaptor.getValue());
        verify(chatMessageRepository, never()).deleteById(anyString());
        verifyNoAssistantAndNoTelemetry();
        verify(retrievalService, never()).searchRetrievalOnly(any());
    }

    @Test
    void llmNotConfiguredOnExistingSessionDeletesOnlyUserMessage() {
        when(chatSessionRepository.findKbIdByIdAndUserId("s1", "u1")).thenReturn(Optional.of("kb1"));
        when(llmClient.isConfigured()).thenReturn(false);
        ArgumentCaptor<String> userMessageIdCaptor = ArgumentCaptor.forClass(String.class);

        captureTask(request("s1"), "u1").run();

        verify(chatSessionRepository, never()).insert(anyString(), anyString(), anyString(), anyString());
        verify(chatMessageRepository).insert(userMessageIdCaptor.capture(), eq("s1"), eq("user"), eq("hello"),
                eq("HYBRID_RRF"));
        verify(chatMessageRepository).deleteById(userMessageIdCaptor.getValue());
        verify(chatSessionRepository, never()).deleteById(anyString());
        verifyNoAssistantAndNoTelemetry();
    }

    @Test
    void llmFailureAfterPartialDeltasDeletesTurnAndDoesNotPersistPartialAnswer() {
        when(llmClient.isConfigured()).thenReturn(true);
        when(retrievalService.searchRetrievalOnly(any())).thenReturn(retrievalResponse());
        doAnswer(invocation -> {
            Consumer<String> onDelta = invocation.getArgument(3);
            onDelta.accept("partial answer");
            throw new LlmException(502, "upstream stream error");
        }).when(llmClient).streamCompletion(anyString(), anyList(), anyString(), any());

        captureTask(request(null), "u1").run();

        ArgumentCaptor<String> sessionIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatSessionRepository).insert(sessionIdCaptor.capture(), eq("kb1"), eq("hello"), eq("u1"));
        verify(chatSessionRepository).deleteById(sessionIdCaptor.getValue());
        verify(chatMessageRepository, never()).deleteById(anyString());
        verifyNoAssistantAndNoTelemetry();
        verify(citationSelector, never()).selectUsed(anyString(), anyString(), anyList(), anyList());
    }

    @Test
    void emptyLlmStreamIsTreatedAsFailureAndCleanedUp() {
        when(chatSessionRepository.findKbIdByIdAndUserId("s1", "u1")).thenReturn(Optional.of("kb1"));
        when(llmClient.isConfigured()).thenReturn(true);
        when(retrievalService.searchRetrievalOnly(any())).thenReturn(retrievalResponse());
        // streamCompletion returns normally without emitting any delta (e.g. all chunks unparseable).

        captureTask(request("s1"), "u1").run();

        ArgumentCaptor<String> userMessageIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatMessageRepository).insert(userMessageIdCaptor.capture(), eq("s1"), eq("user"), eq("hello"),
                eq("HYBRID_RRF"));
        verify(chatMessageRepository).deleteById(userMessageIdCaptor.getValue());
        verify(chatSessionRepository, never()).deleteById(anyString());
        verifyNoAssistantAndNoTelemetry();
    }

    @Test
    void retrievalFailureDeletesTurnAndWritesNoAssistantOrTelemetry() {
        when(llmClient.isConfigured()).thenReturn(true);
        when(retrievalService.searchRetrievalOnly(any())).thenThrow(new IllegalStateException("retrieval down"));

        captureTask(request(null), "u1").run();

        ArgumentCaptor<String> sessionIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatSessionRepository).insert(sessionIdCaptor.capture(), eq("kb1"), eq("hello"), eq("u1"));
        verify(chatSessionRepository).deleteById(sessionIdCaptor.getValue());
        verifyNoAssistantAndNoTelemetry();
    }

    @Test
    void userMessagePersistFailureStillDeletesNewlyCreatedSession() {
        when(chatMessageRepository.insert(anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new IllegalStateException("insert failed"));

        captureTask(request(null), "u1").run();

        ArgumentCaptor<String> sessionIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatSessionRepository).insert(sessionIdCaptor.capture(), eq("kb1"), eq("hello"), eq("u1"));
        verify(chatSessionRepository).deleteById(sessionIdCaptor.getValue());
        verify(chatSessionRepository, never()).touch(anyString());
        verify(retrievalService, never()).searchRetrievalOnly(any());
        verifyNoAssistantAndNoTelemetry();
    }

    @Test
    void touchFailureOnExistingSessionDeletesPersistedUserMessage() {
        when(chatSessionRepository.findKbIdByIdAndUserId("s1", "u1")).thenReturn(Optional.of("kb1"));
        when(chatSessionRepository.touch("s1")).thenThrow(new IllegalStateException("touch failed"));
        ArgumentCaptor<String> userMessageIdCaptor = ArgumentCaptor.forClass(String.class);

        captureTask(request("s1"), "u1").run();

        verify(chatMessageRepository).insert(userMessageIdCaptor.capture(), eq("s1"), eq("user"), eq("hello"),
                eq("HYBRID_RRF"));
        verify(chatMessageRepository).deleteById(userMessageIdCaptor.getValue());
        verify(chatSessionRepository, never()).deleteById(anyString());
        verify(retrievalService, never()).searchRetrievalOnly(any());
        verifyNoAssistantAndNoTelemetry();
    }

    @Test
    void successPathPersistsAssistantCitationsAndTelemetryWithoutCleanup() {
        when(chatSessionRepository.findKbIdByIdAndUserId("s1", "u1")).thenReturn(Optional.of("kb1"));
        when(llmClient.isConfigured()).thenReturn(true);
        RetrievalResponse retrieval = retrievalResponse();
        when(retrievalService.searchRetrievalOnly(any())).thenReturn(retrieval);
        doAnswer(invocation -> {
            Consumer<String> onDelta = invocation.getArgument(3);
            onDelta.accept("answer");
            return null;
        }).when(llmClient).streamCompletion(anyString(), anyList(), anyString(), any());
        ChatCitation used = new ChatCitation("p1", 0, "d1", 1, 0.9);
        when(citationSelector.selectUsed(eq("hello"), eq("answer"), eq(retrieval.getResults()), anyList()))
                .thenReturn(List.of(used));
        when(llmClient.complete(anyString(), anyString())).thenReturn("[\"q1\",\"q2\"]");

        captureTask(request("s1"), "u1").run();

        ArgumentCaptor<String> assistantIdCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatMessageRepository).insert(anyString(), eq("s1"), eq("user"), eq("hello"), eq("HYBRID_RRF"));
        verify(chatMessageRepository).insertAssistantWithCitations(assistantIdCaptor.capture(), eq("s1"),
                eq("answer"), eq("HYBRID_RRF"), eq(List.of(used)), eq("[\"q1\",\"q2\"]"));
        verify(chatSessionRepository, never()).deleteById(anyString());
        verify(chatMessageRepository, never()).deleteById(anyString());
        verify(retrievalLogRepository).save(eq("kb1"), eq(assistantIdCaptor.getValue()),
                eq(RetrievalMode.HYBRID_RRF), eq("hello"), eq(10L), eq(20L), anyLong(), anyLong(),
                eq(retrieval.getResults()));
    }
}
