package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.DocumentFile;
import com.ragkb.dto.DocumentRecord;
import com.ragkb.ingest.DocumentCleanupService;
import com.ragkb.ingest.DocumentIngestService;
import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.PgChunkDeletionRepository;
import com.ragkb.repository.PgChunkRepository;

@ExtendWith(MockitoExtension.class)
class DocumentServiceFileTest {

    @TempDir
    Path tempDir;

    @Mock
    private KnowledgeBaseRepository knowledgeBaseRepository;
    @Mock
    private DocumentRepository documentRepository;
    @Mock
    private PgChunkRepository pgChunkRepository;
    @Mock
    private PgChunkDeletionRepository pgChunkDeletionRepository;
    @Mock
    private Bm25IndexCleaner bm25IndexCleaner;
    @Mock
    private DocumentIngestService documentIngestService;
    @Mock
    private DocumentCleanupService documentCleanupService;
    @Mock
    private AuditLogService auditLogService;

    private DocumentService documentService;

    @BeforeEach
    void setUp() {
        StorageProperties storage = new StorageProperties();
        storage.setRoot(tempDir.toString());
        documentService = new DocumentService(knowledgeBaseRepository, documentRepository,
                pgChunkRepository, pgChunkDeletionRepository, bm25IndexCleaner,
                documentIngestService, documentCleanupService, storage, auditLogService);
    }

    @Test
    void getFileResolvesStoredOriginal() throws Exception {
        Path stored = tempDir.resolve("kb1/doc1/manual.pdf");
        Files.createDirectories(stored.getParent());
        Files.write(stored, new byte[]{1, 2, 3});
        DocumentRecord record = record("kb1/doc1/manual.pdf", "manual.pdf", "application/pdf", 3L);
        when(documentRepository.findById("doc1")).thenReturn(Optional.of(record));

        DocumentFile file = documentService.getFile("doc1");

        assertEquals(stored.toAbsolutePath().normalize(), file.getPath());
        assertEquals("manual.pdf", file.getFilename());
        assertEquals("application/pdf", file.getMimeType());
        assertEquals(3L, file.getSizeBytes());
    }

    @Test
    void getFileUnknownDocumentThrowsNotFound() {
        when(documentRepository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> documentService.getFile("missing"));
    }

    @Test
    void getFileMissingStoredFileThrowsNotFound() {
        DocumentRecord record = record("kb1/doc1/gone.pdf", "gone.pdf", "application/pdf", 3L);
        when(documentRepository.findById("doc1")).thenReturn(Optional.of(record));

        assertThrows(NotFoundException.class, () -> documentService.getFile("doc1"));
    }

    @Test
    void getFileRejectsPathTraversal() {
        DocumentRecord record = record("../outside.pdf", "outside.pdf", "application/pdf", 3L);
        when(documentRepository.findById("doc1")).thenReturn(Optional.of(record));

        assertThrows(NotFoundException.class, () -> documentService.getFile("doc1"));
    }

    private DocumentRecord record(String storagePath, String filename, String mimeType, long size) {
        DocumentRecord record = new DocumentRecord();
        record.setId("doc1");
        record.setKbId("kb1");
        record.setFilename(filename);
        record.setMimeType(mimeType);
        record.setSizeBytes(size);
        record.setStoragePath(storagePath);
        record.setStatus(DocumentRepository.STATUS_READY);
        return record;
    }
}
