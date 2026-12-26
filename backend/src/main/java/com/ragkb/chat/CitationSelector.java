package com.ragkb.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.repository.DocumentRepository;

/**
 * Selects which retrieved documents the finished answer actually used, so the chat UI
 * only shows source chips for those documents. Existing conversation history keeps the
 * filtered citations persisted with the assistant message; retrieval_log still keeps all
 * retrieval candidates.
 *
 * A single-document retrieval short-circuits without an extra LLM call. With multiple
 * documents, one best-effort non-streaming LLM call classifies usage; any failure falls
 * back to the top-ranked document's citations, and an explicit empty selection ([]) shows
 * no sources.
 */
@Component
public class CitationSelector {

    private static final Logger log = LoggerFactory.getLogger(CitationSelector.class);
    private static final int MAX_ANSWER_CHARS = 3000;
    private static final int MAX_EXCERPT_CHARS = 240;
    private static final int MAX_EXCERPTS_PER_DOC = 2;

    private final LlmClient llmClient;
    private final DocumentRepository documentRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CitationSelector(LlmClient llmClient, DocumentRepository documentRepository) {
        this.llmClient = llmClient;
        this.documentRepository = documentRepository;
    }

    public List<ChatCitation> selectUsed(String question, String answer,
                                         List<RetrievalResult> results,
                                         List<ChatCitation> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> docIds = distinctDocIds(results, candidates);
        if (docIds.size() <= 1) {
            return new ArrayList<>(candidates);
        }
        try {
            String raw = llmClient.complete(
                    PromptBuilder.usedDocumentsSystemPrompt(),
                    PromptBuilder.usedDocumentsUserPrompt(question, truncate(answer, MAX_ANSWER_CHARS),
                            buildCandidateDocuments(docIds, results)));
            Optional<Set<Integer>> selected = parseIndices(raw, docIds.size());
            if (selected.isPresent()) {
                Set<Integer> indices = selected.get();
                if (indices.isEmpty()) {
                    return Collections.emptyList();
                }
                Set<String> usedDocIds = new LinkedHashSet<>();
                for (Integer index : indices) {
                    usedDocIds.add(docIds.get(index - 1));
                }
                List<ChatCitation> filtered = new ArrayList<>();
                for (ChatCitation citation : candidates) {
                    if (usedDocIds.contains(citation.getDocId())) {
                        filtered.add(citation);
                    }
                }
                if (!filtered.isEmpty()) {
                    return filtered;
                }
            }
        } catch (Exception ex) {
            log.warn("Used-document selection failed; falling back to top-ranked document: {}", describe(ex));
            return topDocumentCitations(candidates);
        }
        log.warn("Used-document selection output unusable; falling back to top-ranked document");
        return topDocumentCitations(candidates);
    }

    private List<String> distinctDocIds(List<RetrievalResult> results, List<ChatCitation> candidates) {
        Set<String> docIds = new LinkedHashSet<>();
        if (results != null) {
            for (RetrievalResult result : results) {
                if (result != null && result.getDocId() != null) {
                    docIds.add(result.getDocId());
                }
            }
        }
        if (docIds.isEmpty()) {
            for (ChatCitation citation : candidates) {
                if (citation != null && citation.getDocId() != null) {
                    docIds.add(citation.getDocId());
                }
            }
        }
        return new ArrayList<>(docIds);
    }

    private String buildCandidateDocuments(List<String> docIds, List<RetrievalResult> results) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < docIds.size(); i++) {
            String docId = docIds.get(i);
            sb.append('[').append(i + 1).append("] 文件名：").append(resolveFilename(docId)).append('\n');
            int excerpts = 0;
            if (results != null) {
                for (RetrievalResult result : results) {
                    if (result == null || !docId.equals(result.getDocId())) {
                        continue;
                    }
                    String content = normalizeExcerpt(result.getContent());
                    if (content.isEmpty()) {
                        continue;
                    }
                    sb.append("片段：").append(content).append('\n');
                    excerpts++;
                    if (excerpts >= MAX_EXCERPTS_PER_DOC) {
                        break;
                    }
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private String resolveFilename(String docId) {
        try {
            return documentRepository.findById(docId)
                    .map(record -> record.getFilename())
                    .filter(name -> name != null && !name.isBlank())
                    .orElseGet(() -> fallbackName(docId));
        } catch (Exception ex) {
            return fallbackName(docId);
        }
    }

    private String fallbackName(String docId) {
        return "文档 " + (docId.length() > 8 ? docId.substring(0, 8) : docId);
    }

    /**
     * Parses a JSON integer array such as [1] or [1,3]; returns empty when the output is not
     * a usable JSON array, and an empty set for an explicit [] selection. Out-of-range or
     * non-integer items are ignored; an array with no valid item is treated as unusable.
     */
    Optional<Set<Integer>> parseIndices(String raw, int documentCount) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String text = raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("\\s*```$", "");
        }
        int start = text.indexOf('[');
        int end = text.lastIndexOf(']');
        if (start < 0 || end <= start) {
            return Optional.empty();
        }
        try {
            JsonNode array = objectMapper.readTree(text.substring(start, end + 1));
            if (array == null || !array.isArray()) {
                return Optional.empty();
            }
            if (array.isEmpty()) {
                return Optional.of(Collections.emptySet());
            }
            Set<Integer> indices = new LinkedHashSet<>();
            for (JsonNode node : array) {
                Integer index = null;
                if (node.isIntegralNumber()) {
                    index = node.asInt();
                } else if (node.isTextual() && node.asText().trim().matches("\\d+")) {
                    index = Integer.parseInt(node.asText().trim());
                }
                if (index != null && index >= 1 && index <= documentCount) {
                    indices.add(index);
                }
            }
            return indices.isEmpty() ? Optional.empty() : Optional.of(indices);
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    private List<ChatCitation> topDocumentCitations(List<ChatCitation> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        String topDocId = candidates.get(0).getDocId();
        List<ChatCitation> filtered = new ArrayList<>();
        for (ChatCitation citation : candidates) {
            if (citation != null && topDocId != null && topDocId.equals(citation.getDocId())) {
                filtered.add(citation);
            }
        }
        return filtered;
    }

    private String normalizeExcerpt(String content) {
        if (content == null) {
            return "";
        }
        String singleLine = content.replaceAll("\\s+", " ").trim();
        return truncate(singleLine, MAX_EXCERPT_CHARS);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value == null ? "" : value;
        }
        return value.substring(0, maxLength);
    }

    private String describe(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }
}
