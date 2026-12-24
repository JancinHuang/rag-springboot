package com.ragkb.ingest;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.ragkb.dto.DocumentRecord;
import com.ragkb.repository.DocumentRepository;

/**
 * On startup, documents left in non-terminal states (PENDING/PARSING/CHUNKING/EMBEDDING) from a
 * previous run are cleaned up and marked FAILED ("Interrupted by application restart").
 * MySQL being unavailable at startup is logged and does not prevent the application from starting.
 */
@Component
public class IngestRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestRecoveryRunner.class);

    private final DocumentRepository documentRepository;
    private final DocumentCleanupService documentCleanupService;

    public IngestRecoveryRunner(DocumentRepository documentRepository,
                                DocumentCleanupService documentCleanupService) {
        this.documentRepository = documentRepository;
        this.documentCleanupService = documentCleanupService;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<DocumentRecord> interrupted;
        try {
            interrupted = documentRepository.findNonTerminal();
        } catch (Exception ex) {
            log.warn("Ingest recovery skipped: cannot query document table ({})", ex.getMessage());
            return;
        }
        for (DocumentRecord record : interrupted) {
            try {
                log.warn("Recovering interrupted ingest: docId={}, status={}", record.getId(), record.getStatus());
                documentCleanupService.failAndCleanup(record.getId(), "Interrupted by application restart");
            } catch (Exception ex) {
                log.error("Recovery failed for docId={}: {}", record.getId(), ex.getMessage());
            }
        }
    }
}
