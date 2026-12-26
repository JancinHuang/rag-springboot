package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.config.StorageProperties;
import com.ragkb.dto.KnowledgeBaseResponse;
import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.PgChunkDeletionRepository;

@ExtendWith(MockitoExtension.class)
class KnowledgeBaseServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private KnowledgeBaseRepository repository;
    @Mock
    private PgChunkDeletionRepository pgChunkDeletionRepository;
    @Mock
    private Bm25IndexCleaner bm25IndexCleaner;
    @Mock
    private DocumentRepository documentRepository;
    @Mock
    private AuditLogService auditLogService;

    private KnowledgeBaseService knowledgeBaseService;

    @BeforeEach
    void setUp() {
        StorageProperties storage = new StorageProperties();
        storage.setRoot(tempDir.toString());
        knowledgeBaseService = new KnowledgeBaseService(repository, pgChunkDeletionRepository,
                bm25IndexCleaner, documentRepository, storage, auditLogService);
    }

    @Test
    void deleteFollowsFixedOrderAndRemovesStoredFiles() throws Exception {
        Path stored = tempDir.resolve("kb1/doc1/manual.pdf");
        Files.createDirectories(stored.getParent());
        Files.write(stored, new byte[]{1, 2, 3});
        KnowledgeBaseResponse kb = new KnowledgeBaseResponse();
        kb.setId("kb1");
        kb.setName("KB 1");
        when(repository.findById("kb1")).thenReturn(Optional.of(kb));
        when(documentRepository.findStoragePathsByKbId("kb1"))
                .thenReturn(List.of("kb1/doc1/manual.pdf"));

        knowledgeBaseService.delete("kb1");

        InOrder order = inOrder(pgChunkDeletionRepository, bm25IndexCleaner, repository);
        order.verify(pgChunkDeletionRepository).deleteByKbId("kb1");
        order.verify(bm25IndexCleaner).removeByKbId("kb1");
        order.verify(repository).deleteById("kb1");
        assertFalse(Files.exists(stored));
        assertFalse(Files.exists(stored.getParent()));
        assertFalse(Files.exists(tempDir.resolve("kb1")));
    }

    @Test
    void deleteUnknownKbThrowsWithoutSideEffects() {
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> knowledgeBaseService.delete("missing"));
        verify(pgChunkDeletionRepository, never()).deleteByKbId("missing");
        verify(bm25IndexCleaner, never()).removeByKbId("missing");
        verify(documentRepository, never()).findStoragePathsByKbId("missing");
    }
}
