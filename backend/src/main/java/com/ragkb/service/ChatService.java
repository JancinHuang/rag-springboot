package com.ragkb.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.MediaType;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.ragkb.chat.LlmClient;
import com.ragkb.chat.LlmException;
import com.ragkb.chat.LlmMessage;
import com.ragkb.chat.PromptBuilder;
import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.config.AsyncConfig;
import com.ragkb.config.ChatProperties;
import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.ChatCitationsEvent;
import com.ragkb.dto.ChatDeltaEvent;
import com.ragkb.dto.ChatDoneEvent;
import com.ragkb.dto.ChatErrorEvent;
import com.ragkb.dto.ChatStreamRequest;
import com.ragkb.dto.RetrievalResponse;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.dto.RetrievalSearchRequest;
import com.ragkb.dto.RetrievalTelemetry;
import com.ragkb.repository.ChatMessageRepository;
import com.ragkb.repository.ChatSessionRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.RetrievalLogRepository;

/**
 * SSE streaming chat with retrieval and LLM streaming (slices 4A + 4B).
 * Event order: citations -> delta* -> done (or error).
 * Persistence: user message on accept; assistant message + citations on stream end;
 * retrieval_log + items only on successful completion; all assistant-side writes are best-effort.
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int MAX_QUESTION_LENGTH = 2000;
    private static final int TITLE_MAX_LENGTH = 50;

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final RetrievalService retrievalService;
    private final RetrievalLogRepository retrievalLogRepository;
    private final LlmClient llmClient;
    private final ChatProperties chatProperties;
    private final ThreadPoolTaskExecutor chatExecutor;

    public ChatService(KnowledgeBaseRepository knowledgeBaseRepository,
                       ChatSessionRepository chatSessionRepository,
                       ChatMessageRepository chatMessageRepository,
                       RetrievalService retrievalService,
                       RetrievalLogRepository retrievalLogRepository,
                       LlmClient llmClient,
                       ChatProperties chatProperties,
                       @Qualifier(AsyncConfig.CHAT_EXECUTOR) ThreadPoolTaskExecutor chatExecutor) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.chatSessionRepository = chatSessionRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.retrievalService = retrievalService;
        this.retrievalLogRepository = retrievalLogRepository;
        this.llmClient = llmClient;
        this.chatProperties = chatProperties;
        this.chatExecutor = chatExecutor;
    }

    /**
     * Validates synchronously (errors become JSON 400/404 via GlobalExceptionHandler),
     * then returns an SseEmitter processed on the chat executor.
     */
    public SseEmitter stream(ChatStreamRequest request) {
        long startNanos = System.nanoTime();
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String kbId = request.getKbId() == null ? "" : request.getKbId().trim();
        if (kbId.isEmpty()) {
            throw new IllegalArgumentException("kbId is required");
        }
        String rawQuestion = request.getQuestion();
        if (rawQuestion == null || rawQuestion.trim().isEmpty()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        String question = rawQuestion.trim();
        if (question.length() > MAX_QUESTION_LENGTH) {
            throw new IllegalArgumentException("question must be at most " + MAX_QUESTION_LENGTH + " characters");
        }
        RetrievalMode mode = request.getMode();
        if (mode == null) {
            throw new IllegalArgumentException("mode is required");
        }
        if (!knowledgeBaseRepository.existsById(kbId)) {
            throw new NotFoundException("Knowledge base not found: " + kbId);
        }

        String sessionId = request.getSessionId() == null ? null : request.getSessionId().trim();
        boolean newSession;
        if (sessionId == null || sessionId.isEmpty()) {
            sessionId = UUID.randomUUID().toString();
            newSession = true;
        } else {
            Optional<String> sessionKbId = chatSessionRepository.findKbIdById(sessionId);
            if (sessionKbId.isEmpty() || !kbId.equals(sessionKbId.get())) {
                throw new NotFoundException("Conversation not found: " + sessionId);
            }
            newSession = false;
        }

        final String finalSessionId = sessionId;
        final String finalKbId = kbId;
        final String finalQuestion = question;
        final RetrievalMode finalMode = mode;
        final boolean finalNewSession = newSession;
        SseEmitter emitter = new SseEmitter(chatProperties.getSseTimeoutMs());
        emitter.onTimeout(() -> {
            log.warn("Chat SSE timed out: sessionId={}", finalSessionId);
            completeQuietly(emitter);
        });
        emitter.onError(ex -> log.warn("Chat SSE transport error: sessionId={}, {}",
                finalSessionId, describe(ex)));

        try {
            chatExecutor.execute(() -> runStream(emitter, startNanos, finalSessionId, finalKbId,
                    finalQuestion, finalMode, finalNewSession));
        } catch (TaskRejectedException ex) {
            log.warn("Chat executor rejected request: sessionId={}", finalSessionId);
            sendErrorQuietly(emitter, 503, "Chat executor queue is full");
            completeQuietly(emitter);
        }
        return emitter;
    }

    private void runStream(SseEmitter emitter, long startNanos, String sessionId,
                           String kbId, String question, RetrievalMode mode, boolean newSession) {
        String userMessageId = UUID.randomUUID().toString();
        String assistantMessageId = UUID.randomUUID().toString();
        List<ChatCitation> citations = new ArrayList<>();
        StringBuilder answer = new StringBuilder();
        long[] firstDeltaNanos = {-1L};
        long recallMs = 0L;
        long rerankMs = 0L;
        boolean userTurnPersisted = false;
        try {
            // Load prior history before inserting the current user message, then persist the turn.
            List<LlmMessage> history;
            try {
                history = newSession
                        ? Collections.emptyList()
                        : chatMessageRepository.findRecentMessages(sessionId, chatProperties.getHistoryMessages());
                if (newSession) {
                    chatSessionRepository.insert(sessionId, kbId, buildTitle(question));
                }
                chatMessageRepository.insert(userMessageId, sessionId, "user", question, mode.name());
                chatSessionRepository.touch(sessionId);
                userTurnPersisted = true;
            } catch (Exception ex) {
                log.error("Failed to persist user turn: sessionId={}: {}", sessionId, describe(ex));
                sendErrorQuietly(emitter, 500, "Failed to save conversation: " + describe(ex));
                completeQuietly(emitter);
                return;
            }

            if (!llmClient.isConfigured()) {
                throw new LlmException(503,
                        "LLM is not configured: set LLM_MODEL, LLM_BASE_URL and LLM_API_KEY");
            }

            RetrievalSearchRequest retrievalRequest = new RetrievalSearchRequest();
            retrievalRequest.setKbId(kbId);
            retrievalRequest.setQuery(question);
            retrievalRequest.setMode(mode);
            retrievalRequest.setTopK(RetrievalService.DEFAULT_TOP_K);
            retrievalRequest.setRerankTopN(RetrievalService.DEFAULT_RERANK_TOP_N);
            RetrievalResponse retrieval = retrievalService.searchRetrievalOnly(retrievalRequest);
            recallMs = retrieval.getTelemetry().getRecallMs();
            rerankMs = retrieval.getTelemetry().getRerankMs();

            for (RetrievalResult result : retrieval.getResults()) {
                citations.add(new ChatCitation(
                        result.getParentId(),
                        result.getChunkIndex(),
                        result.getDocId(),
                        result.getRank(),
                        result.getScore()));
            }
            sendEvent(emitter, "citations",
                    new ChatCitationsEvent(sessionId, assistantMessageId, citations));

            String systemPrompt = PromptBuilder.systemPrompt();
            String userPrompt = PromptBuilder.userPrompt(question, retrieval.getResults());
            llmClient.streamCompletion(systemPrompt, history, userPrompt, text -> {
                if (firstDeltaNanos[0] < 0) {
                    firstDeltaNanos[0] = System.nanoTime();
                }
                answer.append(text);
                sendEvent(emitter, "delta", new ChatDeltaEvent(text));
            });

            // Success path: persist assistant message + citations, then retrieval telemetry.
            persistAssistantQuietly(sessionId, assistantMessageId, answer.toString(), mode, citations);
            long totalMs = elapsedMs(startNanos);
            long ttftMs = firstDeltaNanos[0] < 0 ? 0L
                    : TimeUnit.NANOSECONDS.toMillis(firstDeltaNanos[0] - startNanos);
            try {
                retrievalLogRepository.save(kbId, assistantMessageId, mode, question,
                        recallMs, rerankMs, ttftMs, totalMs, retrieval.getResults());
            } catch (Exception ex) {
                log.error("Failed to persist chat retrieval telemetry: sessionId={}, messageId={}: {}",
                        sessionId, assistantMessageId, describe(ex));
            }
            RetrievalTelemetry chatTelemetry = new RetrievalTelemetry(recallMs, rerankMs, ttftMs, totalMs);
            sendEvent(emitter, "done",
                    new ChatDoneEvent(sessionId, assistantMessageId, chatTelemetry));
            completeQuietly(emitter);
            log.info("Chat stream done: sessionId={}, messageId={}, mode={}, deltasChars={}, telemetry={}/{}/{}/{}",
                    sessionId, assistantMessageId, mode, answer.length(),
                    chatTelemetry.getRecallMs(), chatTelemetry.getRerankMs(),
                    chatTelemetry.getTtftMs(), chatTelemetry.getTotalMs());
        } catch (ClientDisconnectedException ex) {
            log.info("Chat client disconnected: sessionId={}", sessionId);
            if (userTurnPersisted) {
                persistAssistantQuietly(sessionId, assistantMessageId, answer.toString(), mode, citations);
            }
            completeQuietly(emitter);
        } catch (LlmException ex) {
            log.warn("Chat stream failed: sessionId={}, code={}, message={}",
                    sessionId, ex.getCode(), ex.getMessage());
            if (userTurnPersisted) {
                persistAssistantQuietly(sessionId, assistantMessageId, answer.toString(), mode, citations);
            }
            sendErrorQuietly(emitter, ex.getCode(), ex.getMessage());
            completeQuietly(emitter);
        } catch (Exception ex) {
            log.error("Chat stream error: sessionId={}: {}", sessionId, describe(ex));
            if (userTurnPersisted) {
                persistAssistantQuietly(sessionId, assistantMessageId, answer.toString(), mode, citations);
            }
            sendErrorQuietly(emitter, 500, describe(ex));
            completeQuietly(emitter);
        }
    }

    private void persistAssistantQuietly(String sessionId, String assistantMessageId, String content,
                                         RetrievalMode mode, List<ChatCitation> citations) {
        try {
            chatMessageRepository.insertAssistantWithCitations(
                    assistantMessageId, sessionId, content, mode.name(), citations);
        } catch (Exception ex) {
            log.error("Failed to persist assistant turn/citations: sessionId={}, messageId={}: {}",
                    sessionId, assistantMessageId, describe(ex));
        }
    }

    private void sendEvent(SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event().name(eventName)
                    .data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException ex) {
            throw new ClientDisconnectedException(ex);
        }
    }

    private void sendErrorQuietly(SseEmitter emitter, int code, String message) {
        try {
            emitter.send(SseEmitter.event().name("error")
                    .data(new ChatErrorEvent(code, message == null ? "Chat stream error" : message),
                            MediaType.APPLICATION_JSON));
        } catch (Exception ex) {
            log.debug("Failed to send SSE error event: {}", ex.getMessage());
        }
    }

    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignored) {
            // already completed
        }
    }

    private long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private String buildTitle(String question) {
        String singleLine = question.replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= TITLE_MAX_LENGTH) {
            return singleLine;
        }
        return singleLine.substring(0, TITLE_MAX_LENGTH);
    }

    private String describe(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private static final class ClientDisconnectedException extends RuntimeException {
        private ClientDisconnectedException(Throwable cause) {
            super(cause);
        }
    }
}
