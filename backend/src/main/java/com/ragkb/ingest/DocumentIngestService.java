package com.ragkb.ingest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.ragkb.config.AsyncConfig;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.DocumentRecord;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.PgChunkDeletionRepository;
import com.ragkb.repository.PgChunkRepository;

/**
 * Asynchronous ingestion state machine for slice 2A:
 * PENDING -> PARSING -> CHUNKING -> EMBEDDING (stops here; embeddings stay NULL until slice 2B).
 * Any failure triggers DocumentCleanupService and ends in FAILED.
 */
@Service
public class DocumentIngestService {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestService.class);
    private static final int PARENT_BATCH_SIZE = 50;

    private final DocumentRepository documentRepository;
    private final PgChunkRepository pgChunkRepository;
    private final PgChunkDeletionRepository pgChunkDeletionRepository;
    private final DocumentCleanupService documentCleanupService;
    private final PdfDocumentParser pdfDocumentParser;
    private final DocxDocumentParser docxDocumentParser;
    private final TextChunker textChunker;
    private final StorageProperties storageProperties;

    public DocumentIngestService(DocumentRepository documentRepository,
                                 PgChunkRepository pgChunkRepository,
                                 PgChunkDeletionRepository pgChunkDeletionRepository,
                                 DocumentCleanupService documentCleanupService,
                                 PdfDocumentParser pdfDocumentParser,
                                 DocxDocumentParser docxDocumentParser,
                                 TextChunker textChunker,
                                 StorageProperties storageProperties) {
        this.documentRepository = documentRepository;
        this.pgChunkRepository = pgChunkRepository;
        this.pgChunkDeletionRepository = pgChunkDeletionRepository;
        this.documentCleanupService = documentCleanupService;
        this.pdfDocumentParser = pdfDocumentParser;
        this.docxDocumentParser = docxDocumentParser;
        this.textChunker = textChunker;
        this.storageProperties = storageProperties;
    }

    @Async(AsyncConfig.INGEST_EXECUTOR)
    public void ingest(String docId) {
        try {
            doIngest(docId);
        } catch (Exception ex) {
            log.error("Document ingestion failed for docId={}: {}", docId, describe(ex));
            documentCleanupService.failAndCleanup(docId, describe(ex));
        }
    }

    private void doIngest(String docId) throws Exception {
        Optional<DocumentRecord> maybeRecord = documentRepository.findById(docId);
        if (maybeRecord.isEmpty()) {
            return;
        }
        DocumentRecord record = maybeRecord.get();

        if (documentRepository.transitionStatus(docId, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING) == 0) {
            return;
        }

        Path file = resolveStoragePath(record.getStoragePath());
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Stored file is missing: " + record.getStoragePath());
        }
        DocumentParser parser = selectParser(record);
        ParsedDocument parsed = parser.parse(file);
        for (String warning : parsed.getWarnings()) {
            log.warn("Parse warning for docId={}: {}", docId, warning);
        }
        String text = parsed.getText();
        if (text == null || text.isBlank()) {
            throw new IllegalStateException("No extractable text in document");
        }

        if (documentRepository.transitionStatus(docId, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING) == 0) {
            return;
        }

        List<TextChunker.ParentChunk> parents = textChunker.chunk(text);
        if (parents.isEmpty()) {
            throw new IllegalStateException("No chunks produced from document");
        }

        long totalChildren = 0;
        for (int from = 0; from < parents.size(); from += PARENT_BATCH_SIZE) {
            List<TextChunker.ParentChunk> batch = parents.subList(
                    from, Math.min(from + PARENT_BATCH_SIZE, parents.size()));
            totalChildren += pgChunkRepository.insertBatch(record.getKbId(), docId, batch);
        }

        int updated = documentRepository.transitionStatusWithChunkCount(docId,
                DocumentRepository.STATUS_CHUNKING, DocumentRepository.STATUS_EMBEDDING, totalChildren);
        if (updated == 0) {
            // Document was deleted or failed concurrently while chunks were being written.
            pgChunkDeletionRepository.deleteByDocId(docId);
            return;
        }
        log.info("Document chunking complete: docId={}, parents={}, children={}",
                docId, parents.size(), totalChildren);
    }

    private DocumentParser selectParser(DocumentRecord record) {
        String filename = record.getFilename() == null ? "" : record.getFilename().toLowerCase();
        if (filename.endsWith(".pdf")) {
            return pdfDocumentParser;
        }
        if (filename.endsWith(".docx")) {
            return docxDocumentParser;
        }
        throw new IllegalStateException("Unsupported file type for parsing: " + record.getFilename());
    }

    private Path resolveStoragePath(String storagePath) {
        Path root = Paths.get(storageProperties.getRoot()).toAbsolutePath().normalize();
        Path resolved = root.resolve(storagePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new IllegalStateException("Invalid storage path");
        }
        return resolved;
    }

    private String describe(Exception ex) {
        String msg = ex.getMessage();
        return msg == null || msg.isBlank() ? ex.getClass().getSimpleName() : msg;
    }
}
