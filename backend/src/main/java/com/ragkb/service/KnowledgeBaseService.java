package com.ragkb.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.ragkb.common.ConflictException;
import com.ragkb.common.NotFoundException;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.KnowledgeBaseCreateRequest;
import com.ragkb.dto.KnowledgeBaseResponse;
import com.ragkb.dto.KnowledgeBaseUpdateRequest;
import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.PgChunkDeletionRepository;

@Service
public class KnowledgeBaseService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseService.class);
    private static final int NAME_MAX_LENGTH = 128;
    private static final int DESCRIPTION_MAX_LENGTH = 1024;

    private final KnowledgeBaseRepository repository;
    private final PgChunkDeletionRepository pgChunkDeletionRepository;
    private final Bm25IndexCleaner bm25IndexCleaner;
    private final DocumentRepository documentRepository;
    private final StorageProperties storageProperties;
    private final AuditLogService auditLogService;

    public KnowledgeBaseService(KnowledgeBaseRepository repository,
                                PgChunkDeletionRepository pgChunkDeletionRepository,
                                Bm25IndexCleaner bm25IndexCleaner,
                                DocumentRepository documentRepository,
                                StorageProperties storageProperties,
                                AuditLogService auditLogService) {
        this.repository = repository;
        this.pgChunkDeletionRepository = pgChunkDeletionRepository;
        this.bm25IndexCleaner = bm25IndexCleaner;
        this.documentRepository = documentRepository;
        this.storageProperties = storageProperties;
        this.auditLogService = auditLogService;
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
        KnowledgeBaseResponse created = get(id);
        auditLogService.record("KNOWLEDGE_BASE", id, created.getName(), "CREATE", null, snapshot(created));
        return created;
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
        KnowledgeBaseResponse updated = get(kbId);
        auditLogService.record("KNOWLEDGE_BASE", kbId, updated.getName(), "UPDATE",
                snapshot(existing), snapshot(updated));
        return updated;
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
        KnowledgeBaseResponse existing = repository.findById(kbId)
                .orElseThrow(() -> new NotFoundException("Knowledge base not found: " + kbId));
        // Collect stored file paths before the document rows are cascade-deleted.
        List<String> storagePaths = documentRepository.findStoragePathsByKbId(kbId);
        // Step 1: PostgreSQL rag_kb (child_chunk -> parent_chunk)
        pgChunkDeletionRepository.deleteByKbId(kbId);
        // Step 2: local BM25 index
        bm25IndexCleaner.removeByKbId(kbId);
        // Step 3: MySQL rag_meta metadata last (FK cascades remove dependents)
        repository.deleteById(kbId);
        // Step 4: best-effort removal of uploaded files and their (now empty) directories
        deleteStoredFilesQuietly(storagePaths);
        auditLogService.record("KNOWLEDGE_BASE", kbId, existing.getName(), "DELETE",
                snapshot(existing), null);
    }

    private Map<String, Object> snapshot(KnowledgeBaseResponse kb) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", kb.getId());
        map.put("name", kb.getName());
        map.put("description", kb.getDescription());
        return map;
    }

    private void deleteStoredFilesQuietly(List<String> storagePaths) {
        if (storagePaths == null || storagePaths.isEmpty()) {
            return;
        }
        Path root = Paths.get(storageProperties.getRoot()).toAbsolutePath().normalize();
        for (String storagePath : storagePaths) {
            if (storagePath == null || storagePath.isBlank()) {
                continue;
            }
            try {
                Path file = root.resolve(storagePath).normalize();
                if (!file.startsWith(root)) {
                    log.warn("Skipping stored file outside storage root: {}", storagePath);
                    continue;
                }
                Files.deleteIfExists(file);
                deleteEmptyDirectoryQuietly(file.getParent(), root);
                deleteEmptyDirectoryQuietly(file.getParent() == null ? null : file.getParent().getParent(), root);
            } catch (Exception ex) {
                log.warn("Failed to delete stored file for storagePath={}: {}", storagePath, ex.getMessage());
            }
        }
    }

    private void deleteEmptyDirectoryQuietly(Path directory, Path root) {
        if (directory == null || !directory.startsWith(root) || directory.equals(root)) {
            return;
        }
        try {
            Files.deleteIfExists(directory);
        } catch (Exception ignored) {
            // Directory not empty (e.g. other documents) or already gone; leave it.
        }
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
