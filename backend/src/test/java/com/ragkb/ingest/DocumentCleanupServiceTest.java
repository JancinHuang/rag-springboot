package com.ragkb.ingest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.repository.Bm25IndexCleaner;
import com.ragkb.repository.DocumentRepository;
import com.ragkb.repository.PgChunkDeletionRepository;

@ExtendWith(MockitoExtension.class)
class DocumentCleanupServiceTest {

    private static final String DOC_ID = "doc1";

    @Mock
    private PgChunkDeletionRepository pgChunkDeletionRepository;
    @Mock
    private Bm25IndexCleaner bm25IndexCleaner;
    @Mock
    private DocumentRepository documentRepository;

    private DocumentCleanupService cleanupService;

    @BeforeEach
    void setUp() {
        cleanupService = new DocumentCleanupService(pgChunkDeletionRepository, bm25IndexCleaner, documentRepository);
    }

    @Test
    void failAndCleanupDeletesPgThenBm25ThenMarksFailed() {
        cleanupService.failAndCleanup(DOC_ID, "parse failed");

        InOrder order = inOrder(pgChunkDeletionRepository, bm25IndexCleaner, documentRepository);
        order.verify(pgChunkDeletionRepository).deleteByDocId(DOC_ID);
        order.verify(bm25IndexCleaner).removeByDocId(DOC_ID);
        order.verify(documentRepository).markFailed(DOC_ID, "parse failed");
    }

    @Test
    void blankOrNullMessageDefaultsToIngestFailedAndTrims() {
        cleanupService.failAndCleanup(DOC_ID, null);
        cleanupService.failAndCleanup(DOC_ID, "   ");
        cleanupService.failAndCleanup(DOC_ID, "  boom  ");

        verify(documentRepository, times(2)).markFailed(DOC_ID, "Ingest failed");
        verify(documentRepository).markFailed(DOC_ID, "boom");
    }

    @Test
    void longMessageIsTruncatedTo1024() {
        String longMessage = "x".repeat(2000);

        cleanupService.failAndCleanup(DOC_ID, longMessage);

        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
        verify(documentRepository).markFailed(org.mockito.ArgumentMatchers.eq(DOC_ID), messageCaptor.capture());
        assertEquals(1024, messageCaptor.getValue().length());
        assertEquals(longMessage.substring(0, 1024), messageCaptor.getValue());
    }

    @Test
    void pgCleanupFailureStillRunsBm25AndMarksFailedWithNote() {
        doThrow(new RuntimeException("pg down")).when(pgChunkDeletionRepository).deleteByDocId(DOC_ID);

        cleanupService.failAndCleanup(DOC_ID, "parse failed");

        verify(bm25IndexCleaner).removeByDocId(DOC_ID);
        verify(documentRepository).markFailed(DOC_ID,
                "parse failed; cleanup failed: pg chunk cleanup: pg down");
    }

    @Test
    void bm25CleanupFailureStillMarksFailedWithNote() {
        doThrow(new RuntimeException("bm25 down")).when(bm25IndexCleaner).removeByDocId(DOC_ID);

        cleanupService.failAndCleanup(DOC_ID, "parse failed");

        verify(documentRepository).markFailed(DOC_ID,
                "parse failed; cleanup failed: bm25 cleanup: bm25 down");
    }

    @Test
    void markFailedFailureIsSwallowed() {
        doThrow(new RuntimeException("db down")).when(documentRepository).markFailed(anyString(), anyString());

        assertDoesNotThrow(() -> cleanupService.failAndCleanup(DOC_ID, "parse failed"));

        verify(pgChunkDeletionRepository).deleteByDocId(DOC_ID);
        verify(bm25IndexCleaner).removeByDocId(DOC_ID);
    }
}
