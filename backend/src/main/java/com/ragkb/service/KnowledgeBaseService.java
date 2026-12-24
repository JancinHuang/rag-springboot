package com.ragkb.service;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.ragkb.common.ConflictException;
import com.ragkb.common.NotFoundException;
import com.ragkb.dto.KnowledgeBaseCreateRequest;
import com.ragkb.dto.KnowledgeBaseResponse;
import com.ragkb.dto.KnowledgeBaseUpdateRequest;
import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.PgChunkDeletionRepository;

@Service
public class KnowledgeBaseService {

    private static final int NAME_MAX_LENGTH = 128;
    private static final int DESCRIPTION_MAX_LENGTH = 1024;

    private final KnowledgeBaseRepository repository;
    private final PgChunkDeletionRepository pgChunkDeletionRepository;
    private final Bm25IndexCleaner bm25IndexCleaner;

    public KnowledgeBaseService(KnowledgeBaseRepository repository,
                                PgChunkDeletionRepository pgChunkDeletionRepository,
                                Bm25IndexCleaner bm25IndexCleaner) {
        this.repository = repository;
        this.pgChunkDeletionRepository = pgChunkDeletionRepository;
        this.bm25IndexCleaner = bm25IndexCleaner;
    }

    public List<KnowledgeBaseResponse> list() {
        return repository.findAll();
    }

    public KnowledgeBaseResponse get(String kbId) {
        return repository.findById(kbId)
                .orElseThrow(() -> new NotFoundException("Knowledge base not found: " + kbId));
    }

    public KnowledgeBaseResponse create(KnowledgeBaseCreateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String name = normalizeName(request.getName());
        String description = validateDescription(request.getDescription());
        String id = UUID.randomUUID().toString();
        try {
            repository.insert(id, name, description);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("Knowledge base name already exists: " + name);
        }
        return get(id);
    }

    public KnowledgeBaseResponse update(String kbId, KnowledgeBaseUpdateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        KnowledgeBaseResponse existing = get(kbId);
        String name = request.getName() == null ? existing.getName() : normalizeName(request.getName());
        String description = request.getDescription() == null
                ? existing.getDescription()
                : validateDescription(request.getDescription());
        try {
            int updated = repository.update(kbId, name, description);
            if (updated == 0) {
                throw new NotFoundException("Knowledge base not found: " + kbId);
            }
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("Knowledge base name already exists: " + name);
        }
        return get(kbId);
    }

    /**
     * Cross-database delete in the fixed order of architecture.md §3:
     * (1) PostgreSQL child_chunk -> parent_chunk, (2) local BM25 index, (3) MySQL metadata.
     * This is intentionally non-atomic with no cross-database transaction: each step is an
     * idempotent delete-by-id, so a failed delete is recovered by retrying the same DELETE
     * (application-layer idempotent compensation as approved in architecture.md §3, not an
     * omission). If step 1 or 2 fails, MySQL metadata is left untouched.
     */
    public void delete(String kbId) {
        if (!repository.existsById(kbId)) {
            throw new NotFoundException("Knowledge base not found: " + kbId);
        }
        // Step 1: PostgreSQL rag_kb (child_chunk -> parent_chunk)
        pgChunkDeletionRepository.deleteByKbId(kbId);
        // Step 2: local BM25 index
        bm25IndexCleaner.removeByKbId(kbId);
        // Step 3: MySQL rag_meta metadata last (FK cascades remove dependents)
        repository.deleteById(kbId);
    }

    private String normalizeName(String rawName) {
        if (rawName == null) {
            throw new IllegalArgumentException("Knowledge base name is required");
        }
        String name = rawName.trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Knowledge base name must not be blank");
        }
        if (name.length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("Knowledge base name must be at most " + NAME_MAX_LENGTH + " characters");
        }
        return name;
    }

    private String validateDescription(String description) {
        if (description != null && description.length() > DESCRIPTION_MAX_LENGTH) {
            throw new IllegalArgumentException("Knowledge base description must be at most " + DESCRIPTION_MAX_LENGTH + " characters");
        }
        return description;
    }
}
