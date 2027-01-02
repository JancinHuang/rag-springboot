package com.ragkb.service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.chat.CitationSelector;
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
 * retrieval_log + items only on successful completion. Failed turns (LLM unavailable, LLM
 * error, empty/unparseable stream, retrieval failure, user-turn persist failure) leave no
 * records: no assistant message is written, the user message persisted by this request is
 * deleted, and a session created by this request is deleted (cascade removes messages and
 * citations). Client disconnect / user "stop" keeps the existing behavior of persisting the
 * partial answer.
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int MAX_QUESTION_LENGTH = 2000;
    private static final int TITLE_MAX_LENGTH = 50;
    private static final int MAX_REWRITE_QUERY_LENGTH = 200;
    private static final int MAX_SUGGESTION_ANSWER_CHARS = 3000;
    private static final int MAX_SUGGESTED_QUESTIONS = 3;
    private static final int SUGGESTED_QUESTION_MAX_CHARS = 120;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final RetrievalService retrievalService;
    private final RetrievalLogRepository retrievalLogRepository;
    private final LlmClient llmClient;
    private final CitationSelector citationSelector;
    private final ChatProperties chatProperties;
    private final ThreadPoolTaskExecutor chatExecutor;

    public ChatService(KnowledgeBaseRepository knowledgeBaseRepository,
                       ChatSessionRepository chatSessionRepository,
                       ChatMessageRepository chatMessageRepository,
                       RetrievalService retrievalService,
                       RetrievalLogRepository retrievalLogRepository,
                       LlmClient llmClient,
                       CitationSelector citationSelector,
                       ChatProperties chatProperties,
                       @Qualifier(AsyncConfig.CHAT_EXECUTOR) ThreadPoolTaskExecutor chatExecutor) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.chatSessionRepository = chatSessionRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.retrievalService = retrievalService;
        this.retrievalLogRepository = retrievalLogRepository;
        this.llmClient = llmClient;
        this.citationSelector = citationSelector;
        this.chatProperties = chatProperties;
        this.chatExecutor = chatExecutor;
    }

    /**
     * Validates synchronously (errors become JSON 400/404 via GlobalExceptionHandler),
     * then returns an SseEmitter processed on the chat executor. userId comes from the
     * controller's @AuthenticationPrincipal and is passed explicitly: the async worker
     * never reads SecurityContextHolder (it is not propagated to executor threads).
     */
    public SseEmitter stream(ChatStreamRequest request, String userId) {
        long startNanos = System.nanoTime();
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String ownerId = userId == null ? "" : userId.trim();
        if (ownerId.isEmpty()) {
            throw new IllegalArgumentException("userId is required");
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
            Optional<String> sessionKbId = chatSessionRepository.findKbIdByIdAndUserId(sessionId, ownerId);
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
        final String finalUserId = ownerId;
        SseEmitter emitter = new SseEmitter(chatProperties.getSseTimeoutMs());
        emitter.onTimeout(() -> {
            log.warn("Chat SSE timed out: sessionId={}", finalSessionId);
            completeQuietly(emitter);
        });
        emitter.onError(ex -> log.warn("Chat SSE transport error: sessionId={}, {}",
                finalSessionId, describe(ex)));

        try {
            chatExecutor.execute(() -> runStream(emitter, startNanos, finalSessionId, finalKbId,
                    finalQuestion, finalMode, finalNewSession, finalUserId));
        } catch (TaskRejectedException ex) {
            log.warn("Chat executor rejected request: sessionId={}", finalSessionId);
            sendErrorQuietly(emitter, 503, "Chat executor queue is full");
            completeQuietly(emitter);
        }
        return emitter;
    }

    private void runStream(SseEmitter emitter, long startNanos, String sessionId,
                           String kbId, String question, RetrievalMode mode, boolean newSession,
                           String userId) {
        String userMessageId = UUID.randomUUID().toString();
        String assistantMessageId = UUID.randomUUID().toString();
        List<ChatCitation> citations = new ArrayList<>();
        StringBuilder answer = new StringBuilder();
        long[] firstDeltaNanos = {-1L};
        long recallMs = 0L;
        long rerankMs = 0L;
        boolean sessionCreated = false;
        boolean userMessagePersisted = false;
        try {
            // Load prior history before inserting the current user message, then persist the turn.
            List<LlmMessage> history;
            try {
                history = newSession
                        ? Collections.emptyList()
                        : chatMessageRepository.findRecentMessages(sessionId, chatProperties.getHistoryMessages());
                if (newSession) {
                    chatSessionRepository.insert(sessionId, kbId, buildTitle(question), userId);
                    sessionCreated = true;
                }
                chatMessageRepository.insert(userMessageId, sessionId, "user", question, mode.name());
                userMessagePersisted = true;
                chatSessionRepository.touch(sessionId);
            } catch (Exception ex) {
                log.error("Failed to persist user turn: sessionId={}: {}", sessionId, describe(ex));
                cleanupFailedTurn(newSession, sessionCreated, userMessagePersisted, sessionId, userMessageId);
                sendErrorQuietly(emitter, 500, "Failed to save conversation: " + describe(ex));
                completeQuietly(emitter);
                return;
            }

            if (!llmClient.isConfigured()) {
                throw new LlmException(503,
                        "LLM is not configured: set LLM_MODEL, LLM_BASE_URL and LLM_API_KEY");
            }

            // Optional query rewrite: only the retrieval query changes; the original question
            // stays in the answer prompt, the persisted user message and the session title.
            String retrievalQuery = rewriteQuery(question);

            RetrievalSearchRequest retrievalRequest = new RetrievalSearchRequest();
            retrievalRequest.setKbId(kbId);
            retrievalRequest.setQuery(retrievalQuery);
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
            // A stream that completes without any content (e.g. every chunk unparseable) is a
            // failed generation: clean up the turn instead of persisting an empty assistant message.
            if (answer.toString().trim().isEmpty()) {
                throw new LlmException(502, "LLM returned an empty answer");
            }

            // Success path: keep only the documents the answer actually used (best-effort LLM
            // selection; falls back to the top-ranked document), generate follow-up suggestions
            // (best-effort, [] on failure), persist the assistant message + used citations +
            // suggestions, then retrieval telemetry (which still records every candidate).
            List<ChatCitation> usedCitations = citationSelector.selectUsed(
                    question, answer.toString(), retrieval.getResults(), citations);
            List<String> usedDocIds = usedCitations.stream()
                    .map(ChatCitation::getDocId)
                    .distinct()
                    .toList();
            List<String> suggestedQuestions = generateSuggestedQuestions(question, answer.toString());
            persistAssistantQuietly(sessionId, assistantMessageId, answer.toString(), mode, usedCitations,
                    suggestedQuestions);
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
                    new ChatDoneEvent(sessionId, assistantMessageId, chatTelemetry,
                            suggestedQuestions, usedDocIds));
            completeQuietly(emitter);
            log.info("Chat stream done: sessionId={}, messageId={}, mode={}, deltasChars={}, telemetry={}/{}/{}/{}",
                    sessionId, assistantMessageId, mode, answer.length(),
                    chatTelemetry.getRecallMs(), chatTelemetry.getRerankMs(),
                    chatTelemetry.getTtftMs(), chatTelemetry.getTotalMs());
        } catch (ClientDisconnectedException ex) {
            log.info("Chat client disconnected: sessionId={}", sessionId);
            if (userMessagePersisted) {
                persistAssistantQuietly(sessionId, assistantMessageId, answer.toString(), mode,
                        Collections.emptyList(), Collections.emptyList());
            }
            completeQuietly(emitter);
        } catch (LlmException ex) {
            log.warn("Chat stream failed: sessionId={}, code={}, message={}",
                    sessionId, ex.getCode(), ex.getMessage());
            cleanupFailedTurn(newSession, sessionCreated, userMessagePersisted, sessionId, userMessageId);
            sendErrorQuietly(emitter, ex.getCode(), ex.getMessage());
            completeQuietly(emitter);
        } catch (Exception ex) {
            log.error("Chat stream error: sessionId={}: {}", sessionId, describe(ex));
            cleanupFailedTurn(newSession, sessionCreated, userMessagePersisted, sessionId, userMessageId);
            sendErrorQuietly(emitter, 500, describe(ex));
            completeQuietly(emitter);
        }
    }

    /**
     * Failure cleanup ("failed turns leave no records"): a new session created by this request
     * is deleted (MySQL FK cascades chat_message / message_citation); for an existing session
     * only the user message persisted by this request is deleted. No assistant message is
     * written. Best-effort: cleanup errors are logged and never mask the SSE error event.
     */
    private void cleanupFailedTurn(boolean newSession, boolean sessionCreated, boolean userMessagePersisted,
                                   String sessionId, String userMessageId) {
        if (newSession && sessionCreated) {
            try {
                chatSessionRepository.deleteById(sessionId);
                return;
            } catch (Exception ex) {
                log.error("Failed to delete abandoned session: sessionId={}: {}", sessionId, describe(ex));
            }
        }
        if (userMessagePersisted) {
            try {
                chatMessageRepository.deleteById(userMessageId);
            } catch (Exception ex) {
                log.error("Failed to delete abandoned user message: sessionId={}, messageId={}: {}",
                        sessionId, userMessageId, describe(ex));
            }
        }
    }

    /**
     * Rewrites the question for retrieval when app.chat.query-rewrite-enabled=true.
     * Any LLM failure or unusable output falls back to the original question.
     */
    private String rewriteQuery(String question) {
        if (!chatProperties.isQueryRewriteEnabled()) {
            return question;
        }
        try {
            String raw = llmClient.complete(
                    PromptBuilder.queryRewriteSystemPrompt(),
                    PromptBuilder.queryRewriteUserPrompt(question));
            String rewritten = parseRewriteOutput(raw);
            if (rewritten.isEmpty() || rewritten.length() > MAX_REWRITE_QUERY_LENGTH) {
                log.warn("Query rewrite returned unusable output; using original question: original={}",
                        abbreviateForLog(question));
                return question;
            }
            log.info("Query rewritten: original={} rewritten={}",
                    abbreviateForLog(question), abbreviateForLog(rewritten));
            return rewritten;
        } catch (Exception ex) {
            log.warn("Query rewrite failed; using original question: {}", describe(ex));
            return question;
        }
    }

    /**
     * Extracts {"query": "..."} from the rewrite response; anything else is rejected so
     * the caller falls back to the original question.
     */
    private String parseRewriteOutput(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "");
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            log.warn("Query rewrite output is not a JSON object: {}", abbreviateForLog(raw));
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(text.substring(start, end + 1));
            JsonNode queryNode = root == null ? null : root.path("query");
            if (queryNode == null || !queryNode.isTextual()) {
                log.warn("Query rewrite JSON has no query field: {}", abbreviateForLog(raw));
                return "";
            }
            return cleanRewriteOutput(queryNode.asText());
        } catch (Exception ex) {
            log.warn("Failed to parse query rewrite JSON: {}", abbreviateForLog(raw));
            return "";
        }
    }

    private String cleanRewriteOutput(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim()
                .replaceAll("^[\"'`“”‘’]+|[\"'`“”‘’]+$", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Generates 2-3 follow-up questions from the current question and answer using the
     * non-streaming LLM endpoint. Returns an empty list on any failure (never throws).
     */
    private List<String> generateSuggestedQuestions(String question, String answer) {
        try {
            String answerSnippet = answer == null ? "" : answer;
            if (answerSnippet.length() > MAX_SUGGESTION_ANSWER_CHARS) {
                answerSnippet = answerSnippet.substring(0, MAX_SUGGESTION_ANSWER_CHARS);
            }
            String raw = llmClient.complete(
                    PromptBuilder.suggestedQuestionsSystemPrompt(),
                    PromptBuilder.suggestedQuestionsUserPrompt(question, answerSnippet));
            List<String> parsed = parseSuggestedQuestions(raw);
            if (parsed.isEmpty()) {
                log.info("Suggested questions unavailable; using empty list");
            }
            return parsed;
        } catch (Exception ex) {
            log.warn("Suggested questions generation failed; returning empty list: {}", describe(ex));
            return Collections.emptyList();
        }
    }

    /** Parses a JSON string array tolerantly; any non-array/invalid output yields an empty list. */
    private List<String> parseSuggestedQuestions(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "");
        }
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start < 0 || end <= start) {
            log.warn("Suggested questions output is not a JSON array: {}", abbreviateForLog(raw));
            return Collections.emptyList();
        }
        try {
            JsonNode array = objectMapper.readTree(text.substring(start, end + 1));
            if (array == null || !array.isArray()) {
                return Collections.emptyList();
            }
            Set<String> unique = new LinkedHashSet<>();
            for (JsonNode node : array) {
                if (!node.isTextual()) {
                    continue;
                }
                String item = node.asText().replaceAll("\\s+", " ").trim();
                if (item.isEmpty()) {
                    continue;
                }
                if (item.length() > SUGGESTED_QUESTION_MAX_CHARS) {
                    item = item.substring(0, SUGGESTED_QUESTION_MAX_CHARS);
                }
                unique.add(item);
                if (unique.size() >= MAX_SUGGESTED_QUESTIONS) {
                    break;
                }
            }
            return new ArrayList<>(unique);
        } catch (Exception ex) {
            log.warn("Failed to parse suggested questions: {}", abbreviateForLog(raw));
            return Collections.emptyList();
        }
    }

    private String abbreviateForLog(String value) {
        if (value == null) {
            return "";
        }
        String singleLine = value.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 200 ? singleLine : singleLine.substring(0, 200) + "...";
    }

    private void persistAssistantQuietly(String sessionId, String assistantMessageId, String content,
                                         RetrievalMode mode, List<ChatCitation> citations,
                                         List<String> suggestedQuestions) {
        try {
            chatMessageRepository.insertAssistantWithCitations(
                    assistantMessageId, sessionId, content, mode.name(), citations,
                    suggestedQuestionsJson(suggestedQuestions));
        } catch (Exception ex) {
            log.error("Failed to persist assistant turn/citations: sessionId={}, messageId={}: {}",
                    sessionId, assistantMessageId, describe(ex));
        }
    }

    private String suggestedQuestionsJson(List<String> suggestedQuestions) {
        if (suggestedQuestions == null || suggestedQuestions.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(suggestedQuestions);
        } catch (Exception ex) {
            log.warn("Failed to serialize suggested questions: {}", describe(ex));
            return null;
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
