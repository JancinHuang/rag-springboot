package com.ragkb.ingest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.PgChunkDeletionRepository;

/**
 * Failure cleanup following architecture.md §3:
 * (1) PostgreSQL child_chunk -> parent_chunk, (2) local BM25 index, (3) MySQL metadata last
 * (for a failed ingest the metadata step is marking the document FAILED, not deleting the row,
 * so the error remains visible and the document can be deleted explicitly).
 *
 * Non-atomic by design; cleanup failures are logged and noted in error_message, and the
 * idempotent DELETE endpoint can be used to retry cleanup.
 */
@Service
public class DocumentCleanupService {

    private static final Logger log = LoggerFactory.getLogger(DocumentCleanupService.class);
    private static final int ERROR_MESSAGE_MAX_LENGTH = 1024;

    private final PgChunkDeletionRepository pgChunkDeletionRepository;
    private final Bm25IndexCleaner bm25IndexCleaner;
    private final DocumentRepository documentRepository;

    public DocumentCleanupService(PgChunkDeletionRepository pgChunkDeletionRepository,
                                  Bm25IndexCleaner bm25IndexCleaner,
                                  DocumentRepository documentRepository) {
        this.pgChunkDeletionRepository = pgChunkDeletionRepository;
        this.bm25IndexCleaner = bm25IndexCleaner;
        this.documentRepository = documentRepository;
    }

    /**
     * Cleans up any PG chunks / BM25 entries for the document and marks it FAILED.
     * Never throws: failures are logged and appended to error_message.
     */
    public void failAndCleanup(String docId, String errorMessage) {
        String message = truncate(errorMessage == null || isBlank(errorMessage)
                ? "Ingest failed" : errorMessage.trim());

        try {
            pgChunkDeletionRepository.deleteByDocId(docId);
        } catch (Exception ex) {
            log.error("Cleanup step 1 (PostgreSQL chunks) failed for docId={}", docId, ex);
            message = appendCleanupFailure(message, "pg chunk cleanup: " + describe(ex));
        }

        try {
            bm25IndexCleaner.removeByDocId(docId);
        } catch (Exception ex) {
            log.error("Cleanup step 2 (BM25 index) failed for docId={}", docId, ex);
            message = appendCleanupFailure(message, "bm25 cleanup: " + describe(ex));
        }

        try {
            documentRepository.markFailed(docId, truncate(message));
        } catch (Exception ex) {
            log.error("Cleanup step 3 (mark document FAILED) failed for docId={}", docId, ex);
        }
    }

    private String appendCleanupFailure(String message, String detail) {
        return truncate(message + "; cleanup failed: " + detail);
    }

    private String describe(Exception ex) {
        String msg = ex.getMessage();
        return msg == null || msg.isBlank() ? ex.getClass().getSimpleName() : msg;
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() <= ERROR_MESSAGE_MAX_LENGTH) {
            return value;
        }
        return value.substring(0, ERROR_MESSAGE_MAX_LENGTH);
    }

    private boolean isBlank(String value) {
        return value.trim().isEmpty();
    }
}
