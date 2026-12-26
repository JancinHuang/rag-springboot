package com.ragkb.service;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.ragkb.common.NotFoundException;
import com.ragkb.dto.SampleQuestionRequest;
import com.ragkb.dto.SampleQuestionResponse;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.SampleQuestionRepository;

/**
 * CRUD for configurable chat welcome-screen example questions, scoped per knowledge base.
 */
@Service
public class SampleQuestionService {

    private static final int QUESTION_MAX_LENGTH = 500;
    private static final int SORT_ORDER_MAX = 9999;

    private final SampleQuestionRepository sampleQuestionRepository;
    private final KnowledgeBaseRepository knowledgeBaseRepository;

    public SampleQuestionService(SampleQuestionRepository sampleQuestionRepository,
                                 KnowledgeBaseRepository knowledgeBaseRepository) {
        this.sampleQuestionRepository = sampleQuestionRepository;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
    }

    public List<SampleQuestionResponse> list(String kbId) {
        if (kbId == null || kbId.trim().isEmpty()) {
            return sampleQuestionRepository.findAll();
        }
        String id = kbId.trim();
        requireKnowledgeBase(id);
        return sampleQuestionRepository.findByKbId(id);
    }

    public List<SampleQuestionResponse> listForKb(String kbId) {
        String id = kbId == null ? "" : kbId.trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("kbId is required");
        }
        requireKnowledgeBase(id);
        return sampleQuestionRepository.findByKbId(id);
    }

    public SampleQuestionResponse create(SampleQuestionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String kbId = request.getKbId() == null ? "" : request.getKbId().trim();
        if (kbId.isEmpty()) {
            throw new IllegalArgumentException("kbId is required");
        }
        requireKnowledgeBase(kbId);
        String question = normalizeQuestion(request.getQuestion());
        int sortOrder = normalizeSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        String id = UUID.randomUUID().toString();
        sampleQuestionRepository.insert(id, kbId, question, sortOrder);
        return sampleQuestionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Sample question not found: " + id));
    }

    public SampleQuestionResponse update(String id, SampleQuestionRequest request) {
        SampleQuestionResponse existing = sampleQuestionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Sample question not found: " + id));
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String kbId = existing.getKbId();
        if (request.getKbId() != null) {
            String candidate = request.getKbId().trim();
            if (candidate.isEmpty()) {
                throw new IllegalArgumentException("kbId must not be blank");
            }
            requireKnowledgeBase(candidate);
            kbId = candidate;
        }
        String question = request.getQuestion() == null
                ? existing.getQuestion()
                : normalizeQuestion(request.getQuestion());
        int sortOrder = request.getSortOrder() == null
                ? existing.getSortOrder()
                : normalizeSortOrder(request.getSortOrder());
        sampleQuestionRepository.update(id, kbId, question, sortOrder);
        return sampleQuestionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Sample question not found: " + id));
    }

    public void delete(String id) {
        if (sampleQuestionRepository.findById(id).isEmpty()) {
            throw new NotFoundException("Sample question not found: " + id);
        }
        sampleQuestionRepository.deleteById(id);
    }

    private void requireKnowledgeBase(String kbId) {
        if (!knowledgeBaseRepository.existsById(kbId)) {
            throw new NotFoundException("Knowledge base not found: " + kbId);
        }
    }

    private String normalizeQuestion(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("question is required");
        }
        String question = raw.trim();
        if (question.isEmpty()) {
            throw new IllegalArgumentException("question must not be blank");
        }
        if (question.length() > QUESTION_MAX_LENGTH) {
            throw new IllegalArgumentException("question must be at most " + QUESTION_MAX_LENGTH + " characters");
        }
        return question;
    }

    private int normalizeSortOrder(int sortOrder) {
        if (sortOrder < 0 || sortOrder > SORT_ORDER_MAX) {
            throw new IllegalArgumentException("sortOrder must be between 0 and " + SORT_ORDER_MAX);
        }
        return sortOrder;
    }
}
