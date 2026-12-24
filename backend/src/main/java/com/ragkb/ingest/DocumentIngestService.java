package com.ragkb.ingest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.ragkb.config.AsyncConfig;
import com.ragkb.config.EmbeddingProperties;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.ChildChunkIndexRow;
import com.ragkb.dto.DocumentRecord;
import com.ragkb.embedding.EmbeddingClient;
import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.PgChunkDeletionRepository;
import com.ragkb.repository.PgChunkRepository;
import com.ragkb.repository.lucene.LuceneBm25Index;

/**
 * Asynchronous ingestion state machine (slice 2B):
 * PENDING -> PARSING -> CHUNKING -> EMBEDDING -> READY.
 * After chunking, child chunks are embedded into child_chunk.embedding (vector(1024)), indexed
 * into the local Lucene BM25 index, and only then is the document marked READY.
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
    private final EmbeddingClient embeddingClient;
    private final EmbeddingProperties embeddingProperties;
    private final LuceneBm25Index luceneBm25Index;
    private final Bm25IndexCleaner bm25IndexCleaner;

    public DocumentIngestService(DocumentRepository documentRepository,
                                 PgChunkRepository pgChunkRepository,
                                 PgChunkDeletionRepository pgChunkDeletionRepository,
                                 DocumentCleanupService documentCleanupService,
                                 PdfDocumentParser pdfDocumentParser,
                                 DocxDocumentParser docxDocumentParser,
                                 TextChunker textChunker,
                                 StorageProperties storageProperties,
                                 EmbeddingClient embeddingClient,
                                 EmbeddingProperties embeddingProperties,
                                 LuceneBm25Index luceneBm25Index,
                                 Bm25IndexCleaner bm25IndexCleaner) {
        this.documentRepository = documentRepository;
        this.pgChunkRepository = pgChunkRepository;
        this.pgChunkDeletionRepository = pgChunkDeletionRepository;
        this.documentCleanupService = documentCleanupService;
        this.pdfDocumentParser = pdfDocumentParser;
        this.docxDocumentParser = docxDocumentParser;
        this.textChunker = textChunker;
        this.storageProperties = storageProperties;
        this.embeddingClient = embeddingClient;
        this.embeddingProperties = embeddingProperties;
        this.luceneBm25Index = luceneBm25Index;
        this.bm25IndexCleaner = bm25IndexCleaner;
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

        embedAndIndex(docId, record, totalChildren);
    }

    private void embedAndIndex(String docId, DocumentRecord record, long expectedChildren) {
        int batchSize = Math.max(1, embeddingProperties.getBatchSize());
        while (true) {
            List<PgChunkRepository.ChildChunkRef> batch =
                    pgChunkRepository.findUnembeddedChildren(docId, batchSize);
            if (batch.isEmpty()) {
                break;
            }
            List<String> texts = new ArrayList<>(batch.size());
            List<String> ids = new ArrayList<>(batch.size());
            for (PgChunkRepository.ChildChunkRef ref : batch) {
                ids.add(ref.getId());
                texts.add(ref.getContent());
            }
            List<float[]> vectors = embeddingClient.embedBatch(texts);
            if (vectors == null || vectors.size() != ids.size()) {
                throw new IllegalStateException("Embedding count mismatch: expected " + ids.size()
                        + ", actual " + (vectors == null ? 0 : vectors.size()));
            }
            for (float[] vector : vectors) {
                int actualDim = vector == null ? 0 : vector.length;
                if (actualDim != EmbeddingClient.DIMENSION) {
                    throw new IllegalStateException("Embedding dimension mismatch: provider="
                            + embeddingClient.provider() + ", expected=" + EmbeddingClient.DIMENSION
                            + ", actual=" + actualDim);
                }
            }
            pgChunkRepository.updateEmbeddings(ids, vectors);
        }

        long missing = pgChunkRepository.countUnembeddedChildren(docId);
        long totalChildren = pgChunkRepository.countChildrenByDocId(docId);
        if (missing != 0 || totalChildren <= 0 || totalChildren != expectedChildren) {
            throw new IllegalStateException("Embedding verification failed: missing=" + missing
                    + ", children=" + totalChildren + ", expected=" + expectedChildren);
        }

        List<ChildChunkIndexRow> indexRows = pgChunkRepository.findChildChunksForIndex(docId);
        if (indexRows.size() != totalChildren) {
            throw new IllegalStateException("BM25 index row count mismatch: expected=" + totalChildren
                    + ", actual=" + indexRows.size());
        }
        luceneBm25Index.indexChunks(indexRows);

        int updated = documentRepository.transitionStatusWithChunkCount(docId,
                DocumentRepository.STATUS_EMBEDDING, DocumentRepository.STATUS_READY, totalChildren);
        if (updated == 0) {
            // Document deleted or failed concurrently after embeddings/index were written.
            pgChunkDeletionRepository.deleteByDocId(docId);
            bm25IndexCleaner.removeByDocId(docId);
            return;
        }
        log.info("Document READY: docId={}, children={}, embeddingProvider={}",
                docId, totalChildren, embeddingClient.provider());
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
