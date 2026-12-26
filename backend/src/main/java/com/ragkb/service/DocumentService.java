package com.ragkb.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.ragkb.common.NotFoundException;
import com.ragkb.common.PayloadTooLargeException;
import com.ragkb.common.UnsupportedFileTypeException;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.DocumentChunkResponse;
import com.ragkb.dto.DocumentFile;
import com.ragkb.dto.DocumentRecord;
import com.ragkb.dto.DocumentResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.ingest.DocumentCleanupService;
import com.ragkb.ingest.DocumentIngestService;
import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.PgChunkDeletionRepository;
import com.ragkb.repository.PgChunkRepository;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    public static final long MAX_FILE_SIZE_BYTES = 100L * 1024 * 1024;
    private static final String PDF_EXTENSION = ".pdf";
    private static final String DOCX_EXTENSION = ".docx";
    private static final String PDF_MIME = "application/pdf";
    private static final String DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final DocumentRepository documentRepository;
    private final PgChunkRepository pgChunkRepository;
    private final PgChunkDeletionRepository pgChunkDeletionRepository;
    private final Bm25IndexCleaner bm25IndexCleaner;
    private final DocumentIngestService documentIngestService;
    private final DocumentCleanupService documentCleanupService;
    private final StorageProperties storageProperties;
    private final AuditLogService auditLogService;

    public DocumentService(KnowledgeBaseRepository knowledgeBaseRepository,
                           DocumentRepository documentRepository,
                           PgChunkRepository pgChunkRepository,
                           PgChunkDeletionRepository pgChunkDeletionRepository,
                           Bm25IndexCleaner bm25IndexCleaner,
                           DocumentIngestService documentIngestService,
                           DocumentCleanupService documentCleanupService,
                           StorageProperties storageProperties,
                           AuditLogService auditLogService) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.documentRepository = documentRepository;
        this.pgChunkRepository = pgChunkRepository;
        this.pgChunkDeletionRepository = pgChunkDeletionRepository;
        this.bm25IndexCleaner = bm25IndexCleaner;
        this.documentIngestService = documentIngestService;
        this.documentCleanupService = documentCleanupService;
        this.storageProperties = storageProperties;
        this.auditLogService = auditLogService;
    }

    public DocumentResponse upload(String kbId, MultipartFile file) {
        if (!knowledgeBaseRepository.existsById(kbId)) {
            throw new NotFoundException("Knowledge base not found: " + kbId);
        }
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file must not be empty");
        }
        String rawName = file.getOriginalFilename();
        String sanitizedFilename = sanitizeFilename(rawName);
        String lower = sanitizedFilename.toLowerCase();
        String extension;
        String mimeType;
        if (lower.endsWith(PDF_EXTENSION)) {
            extension = PDF_EXTENSION;
            mimeType = PDF_MIME;
        } else if (lower.endsWith(DOCX_EXTENSION)) {
            extension = DOCX_EXTENSION;
            mimeType = DOCX_MIME;
        } else {
            throw new UnsupportedFileTypeException("Unsupported file type; only PDF and DOCX are allowed");
        }
        long size = file.getSize();
        if (size > MAX_FILE_SIZE_BYTES) {
            throw new PayloadTooLargeException("Uploaded file exceeds the maximum allowed size (100MB)");
        }

        String docId = UUID.randomUUID().toString();
        String relativePath = kbId + "/" + docId + "/" + sanitizedFilename;
        Path root = Paths.get(storageProperties.getRoot()).toAbsolutePath().normalize();
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("Invalid filename");
        }
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to store uploaded file: " + ex.getMessage(), ex);
        }

        try {
            documentRepository.insert(docId, kbId, sanitizedFilename, mimeType, size, relativePath);
        } catch (RuntimeException ex) {
            deleteQuietly(target);
            throw ex;
        }

        try {
            documentIngestService.ingest(docId);
        } catch (TaskRejectedException ex) {
            documentCleanupService.failAndCleanup(docId, "Ingest queue full");
            DocumentResponse rejected = documentRepository.findById(docId)
                    .map(DocumentRecord::toResponse)
                    .orElseThrow(() -> new NotFoundException("Document not found: " + docId));
            auditLogService.record("DOCUMENT", docId, rejected.getFilename(), "CREATE", null, snapshot(rejected));
            return rejected;
        }

        DocumentRecord stored = documentRepository.findById(docId)
                .orElseThrow(() -> new NotFoundException("Document not found: " + docId));
        DocumentResponse response = stored.toResponse();
        // Upload response always reports the just-created PENDING state, even if the worker already advanced.
        response.setStatus(DocumentRepository.STATUS_PENDING);
        response.setErrorMessage(null);
        auditLogService.record("DOCUMENT", docId, response.getFilename(), "CREATE", null, snapshot(response));
        return response;
    }

    private Map<String, Object> snapshot(DocumentResponse doc) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", doc.getId());
        map.put("kbId", doc.getKbId());
        map.put("filename", doc.getFilename());
        map.put("mimeType", doc.getMimeType());
        map.put("sizeBytes", doc.getSizeBytes());
        map.put("status", doc.getStatus());
        map.put("chunkCount", doc.getChunkCount());
        return map;
    }

    private Map<String, Object> snapshot(DocumentRecord doc) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", doc.getId());
        map.put("kbId", doc.getKbId());
        map.put("filename", doc.getFilename());
        map.put("mimeType", doc.getMimeType());
        map.put("sizeBytes", doc.getSizeBytes());
        map.put("status", doc.getStatus());
        map.put("chunkCount", doc.getChunkCount());
        return map;
    }

    public PageResponse<DocumentResponse> list(String kbId, int page, int size) {
        if (!knowledgeBaseRepository.existsById(kbId)) {
            throw new NotFoundException("Knowledge base not found: " + kbId);
        }
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size must be between 1 and 100");
        }
        long total = documentRepository.countByKbId(kbId);
        int offset = (page - 1) * size;
        List<DocumentResponse> items = documentRepository.findByKbId(kbId, size, offset).stream()
                .map(DocumentRecord::toResponse)
                .collect(Collectors.toList());
        return new PageResponse<>(page, size, total, items);
    }

    public DocumentResponse get(String docId) {
        return documentRepository.findById(docId)
                .map(DocumentRecord::toResponse)
                .orElseThrow(() -> new NotFoundException("Document not found: " + docId));
    }

    public List<DocumentChunkResponse> listChunks(String docId) {
        if (documentRepository.findById(docId).isEmpty()) {
            throw new NotFoundException("Document not found: " + docId);
        }
        return pgChunkRepository.findParentChunksWithChildCount(docId);
    }

    /**
     * Resolves the stored original file (PDF/DOCX) for inline preview or download.
     */
    public DocumentFile getFile(String docId) {
        DocumentRecord record = documentRepository.findById(docId)
                .orElseThrow(() -> new NotFoundException("Document not found: " + docId));
        if (record.getStoragePath() == null || record.getStoragePath().isBlank()) {
            throw new NotFoundException("Document file not found: " + docId);
        }
        Path root = Paths.get(storageProperties.getRoot()).toAbsolutePath().normalize();
        Path file = root.resolve(record.getStoragePath()).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            throw new NotFoundException("Document file not found: " + docId);
        }
        return new DocumentFile(file, record.getFilename(), record.getMimeType(), record.getSizeBytes());
    }

    /**
     * Same fixed cleanup order as architecture.md §3, idempotent delete-by-id:
     * (1) PostgreSQL child_chunk -> parent_chunk, (2) local BM25 index, (3) MySQL document row.
     */
    public void delete(String docId) {
        DocumentRecord record = documentRepository.findById(docId)
                .orElseThrow(() -> new NotFoundException("Document not found: " + docId));
        pgChunkDeletionRepository.deleteByDocId(docId);
        bm25IndexCleaner.removeByDocId(docId);
        documentRepository.deleteById(docId);
        deleteStoredFileQuietly(record.getStoragePath());
        auditLogService.record("DOCUMENT", docId, record.getFilename(), "DELETE", snapshot(record), null);
    }

    private void deleteStoredFileQuietly(String storagePath) {
        if (storagePath == null) {
            return;
        }
        try {
            Path root = Paths.get(storageProperties.getRoot()).toAbsolutePath().normalize();
            Path file = root.resolve(storagePath).normalize();
            if (file.startsWith(root)) {
                Files.deleteIfExists(file);
                deleteEmptyDirectoryQuietly(file.getParent(), root);
                deleteEmptyDirectoryQuietly(file.getParent() == null ? null : file.getParent().getParent(), root);
            }
        } catch (Exception ex) {
            log.warn("Failed to delete stored file for storagePath={}: {}", storagePath, ex.getMessage());
        }
    }

    private void deleteEmptyDirectoryQuietly(Path directory, Path root) {
        if (directory == null || !directory.startsWith(root) || directory.equals(root)) {
            return;
        }
        try {
            Files.deleteIfExists(directory);
        } catch (Exception ignored) {
            // Directory not empty or already gone; leave it.
        }
    }

    private void deleteQuietly(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private String sanitizeFilename(String originalFilename) {
        if (originalFilename == null) {
            return "document";
        }
        String normalized = originalFilename.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String base = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        String sanitized = base.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (sanitized.isEmpty() || sanitized.equals(".") || sanitized.equals("..")) {
            return "document";
        }
        return sanitized;
    }
}
