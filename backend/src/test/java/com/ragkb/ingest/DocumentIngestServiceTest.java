package com.ragkb.ingest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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

@ExtendWith(MockitoExtension.class)
class DocumentIngestServiceTest {

    private static final String DOC_ID = "doc1";
    private static final String KB_ID = "kb1";
    private static final String EXTRACTED_TEXT = "extracted text";

    @TempDir
    Path tempDir;

    @Mock
    private DocumentRepository documentRepository;
    @Mock
    private PgChunkRepository pgChunkRepository;
    @Mock
    private PgChunkDeletionRepository pgChunkDeletionRepository;
    @Mock
    private DocumentCleanupService documentCleanupService;
    @Mock
    private PdfDocumentParser pdfDocumentParser;
    @Mock
    private DocxDocumentParser docxDocumentParser;
    @Mock
    private TextChunker textChunker;
    @Mock
    private EmbeddingClient embeddingClient;
    @Mock
    private LuceneBm25Index luceneBm25Index;
    @Mock
    private Bm25IndexCleaner bm25IndexCleaner;

    private StorageProperties storageProperties;
    private EmbeddingProperties embeddingProperties;
    private DocumentIngestService ingestService;

    @BeforeEach
    void setUp() {
        storageProperties = new StorageProperties();
        storageProperties.setRoot(tempDir.toString());
        embeddingProperties = new EmbeddingProperties();
        embeddingProperties.setBatchSize(2);
        ingestService = buildService();
    }

    private DocumentIngestService buildService() {
        return new DocumentIngestService(documentRepository, pgChunkRepository, pgChunkDeletionRepository,
                documentCleanupService, pdfDocumentParser, docxDocumentParser, textChunker, storageProperties,
                embeddingClient, embeddingProperties, luceneBm25Index, bm25IndexCleaner);
    }

    private static DocumentRecord record(String filename, String storagePath) {
        DocumentRecord record = new DocumentRecord();
        record.setId(DOC_ID);
        record.setKbId(KB_ID);
        record.setFilename(filename);
        record.setMimeType("application/pdf");
        record.setSizeBytes(3);
        record.setStoragePath(storagePath);
        record.setStatus(DocumentRepository.STATUS_PENDING);
        return record;
    }

    private void createStoredFile(String relativePath) throws IOException {
        Path file = tempDir.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[]{1, 2, 3});
    }

    private static TextChunker.ParentChunk parent(int parentIndex, int childCount) {
        List<TextChunker.ChildChunk> children = new ArrayList<>();
        for (int i = 0; i < childCount; i++) {
            children.add(new TextChunker.ChildChunk(i, "child-" + parentIndex + "-" + i,
                    parentIndex * 100 + i, parentIndex * 100 + i + 10));
        }
        return new TextChunker.ParentChunk(parentIndex, "parent-" + parentIndex,
                parentIndex * 100, parentIndex * 100 + 50, children);
    }

    private static PgChunkRepository.ChildChunkRef ref(String id, String content) {
        return new PgChunkRepository.ChildChunkRef(id, content);
    }

    private static List<float[]> vectors(int count) {
        List<float[]> vectors = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            vectors.add(new float[EmbeddingClient.DIMENSION]);
        }
        return vectors;
    }

    private static List<ChildChunkIndexRow> indexRows(int count) {
        List<ChildChunkIndexRow> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ChildChunkIndexRow row = new ChildChunkIndexRow();
            row.setId("c" + i);
            row.setKbId(KB_ID);
            row.setDocId(DOC_ID);
            row.setParentId("p" + i);
            row.setChunkIndex(i);
            row.setContent("content-" + i);
            rows.add(row);
        }
        return rows;
    }

    private void stubStatusTransitions(int totalChildren) {
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING)).thenReturn(1);
        when(documentRepository.transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_CHUNKING,
                DocumentRepository.STATUS_EMBEDDING, totalChildren)).thenReturn(1);
        when(documentRepository.transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, totalChildren)).thenReturn(1);
    }

    private void stubEmbeddingBatches(List<PgChunkRepository.ChildChunkRef> refs, int batchSize) {
        List<List<PgChunkRepository.ChildChunkRef>> batches = new ArrayList<>();
        for (int i = 0; i < refs.size(); i += batchSize) {
            batches.add(refs.subList(i, Math.min(i + batchSize, refs.size())));
        }
        Iterator<List<PgChunkRepository.ChildChunkRef>> iterator = batches.iterator();
        when(pgChunkRepository.findUnembeddedChildren(eq(DOC_ID), eq(batchSize)))
                .thenAnswer(invocation -> iterator.hasNext() ? iterator.next() : List.of());
        when(embeddingClient.embedBatch(anyList()))
                .thenAnswer(invocation -> vectors(((List<?>) invocation.getArgument(0)).size()));
        lenient().when(embeddingClient.provider()).thenReturn("test");
    }

    private void stubVerification(int totalChildren) {
        when(pgChunkRepository.countUnembeddedChildren(DOC_ID)).thenReturn(0L);
        when(pgChunkRepository.countChildrenByDocId(DOC_ID)).thenReturn((long) totalChildren);
        when(pgChunkRepository.findChildChunksForIndex(DOC_ID)).thenReturn(indexRows(totalChildren));
    }

    private void stubSingleChildHappyFlow(String filename, String storagePath, DocumentParser parser,
                                          ParsedDocument parsed, int configuredBatchSize) throws Exception {
        embeddingProperties.setBatchSize(configuredBatchSize);
        ingestService = buildService();
        int effectiveBatchSize = Math.max(1, configuredBatchSize);
        createStoredFile(storagePath);
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record(filename, storagePath)));
        stubStatusTransitions(1);
        when(parser.parse(any(Path.class))).thenReturn(parsed);
        when(textChunker.chunk(parsed.getText())).thenReturn(List.of(parent(0, 1)));
        when(pgChunkRepository.insertBatch(eq(KB_ID), eq(DOC_ID), anyList())).thenReturn(1);
        stubEmbeddingBatches(List.of(ref("c0", "child-0")), effectiveBatchSize);
        stubVerification(1);
    }

    private void stubIngestUntilEmbedding(List<TextChunker.ParentChunk> parents, int totalChildren) throws Exception {
        createStoredFile("kb1/doc1/manual.pdf");
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING)).thenReturn(1);
        when(pdfDocumentParser.parse(any(Path.class))).thenReturn(new ParsedDocument(EXTRACTED_TEXT, List.of()));
        when(textChunker.chunk(EXTRACTED_TEXT)).thenReturn(parents);
        when(pgChunkRepository.insertBatch(eq(KB_ID), eq(DOC_ID), anyList())).thenReturn(totalChildren);
        when(documentRepository.transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_CHUNKING,
                DocumentRepository.STATUS_EMBEDDING, totalChildren)).thenReturn(1);
    }

    @Test
    void happyPathRunsStateMachineInOrderAndIndexesChunks() throws Exception {
        createStoredFile("kb1/doc1/manual.pdf");
        List<TextChunker.ParentChunk> parents = List.of(parent(0, 2), parent(1, 1));
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        stubStatusTransitions(3);
        when(pdfDocumentParser.parse(any(Path.class)))
                .thenReturn(new ParsedDocument(EXTRACTED_TEXT, List.of("page 2: no extractable text")));
        when(textChunker.chunk(EXTRACTED_TEXT)).thenReturn(parents);
        when(pgChunkRepository.insertBatch(eq(KB_ID), eq(DOC_ID), anyList())).thenReturn(3);
        stubEmbeddingBatches(List.of(ref("c0", "child-0"), ref("c1", "child-1"), ref("c2", "child-2")), 2);
        stubVerification(3);

        ingestService.ingest(DOC_ID);

        InOrder order = inOrder(documentRepository, pgChunkRepository, luceneBm25Index);
        order.verify(documentRepository).transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING);
        order.verify(documentRepository).transitionStatus(DOC_ID, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING);
        order.verify(pgChunkRepository).insertBatch(eq(KB_ID), eq(DOC_ID), anyList());
        order.verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_CHUNKING,
                DocumentRepository.STATUS_EMBEDDING, 3L);
        order.verify(luceneBm25Index).indexChunks(anyList());
        order.verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 3L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> idsCaptor = ArgumentCaptor.forClass(List.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<float[]>> vectorsCaptor = ArgumentCaptor.forClass(List.class);
        verify(pgChunkRepository, times(2)).updateEmbeddings(idsCaptor.capture(), vectorsCaptor.capture());
        assertEquals(List.of("c0", "c1"), idsCaptor.getAllValues().get(0));
        assertEquals(List.of("c2"), idsCaptor.getAllValues().get(1));
        assertEquals(2, vectorsCaptor.getAllValues().get(0).size());
        assertEquals(1, vectorsCaptor.getAllValues().get(1).size());

        verifyNoInteractions(documentCleanupService, pgChunkDeletionRepository, bm25IndexCleaner, docxDocumentParser);
    }

    @Test
    void parentsAreInsertedInBatchesOf50() throws Exception {
        embeddingProperties.setBatchSize(100);
        ingestService = buildService();
        createStoredFile("kb1/doc1/manual.pdf");
        List<TextChunker.ParentChunk> parents = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            parents.add(parent(i, 1));
        }
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        stubStatusTransitions(51);
        when(pdfDocumentParser.parse(any(Path.class))).thenReturn(new ParsedDocument(EXTRACTED_TEXT, List.of()));
        when(textChunker.chunk(EXTRACTED_TEXT)).thenReturn(parents);
        when(pgChunkRepository.insertBatch(eq(KB_ID), eq(DOC_ID), anyList()))
                .thenAnswer(invocation -> ((List<?>) invocation.getArgument(2)).size());
        List<PgChunkRepository.ChildChunkRef> refs = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            refs.add(ref("c" + i, "child-" + i));
        }
        stubEmbeddingBatches(refs, 100);
        stubVerification(51);

        ingestService.ingest(DOC_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<TextChunker.ParentChunk>> batchCaptor = ArgumentCaptor.forClass(List.class);
        verify(pgChunkRepository, times(2)).insertBatch(eq(KB_ID), eq(DOC_ID), batchCaptor.capture());
        assertEquals(50, batchCaptor.getAllValues().get(0).size());
        assertEquals(1, batchCaptor.getAllValues().get(1).size());
        verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_CHUNKING,
                DocumentRepository.STATUS_EMBEDDING, 51L);
        verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 51L);
        verifyNoInteractions(documentCleanupService);
    }

    @Test
    void pdfParserSelectedForPdfFilenameCaseInsensitive() throws Exception {
        stubSingleChildHappyFlow("MANUAL.PDF", "kb1/doc1/MANUAL.PDF", pdfDocumentParser,
                new ParsedDocument(EXTRACTED_TEXT, List.of()), 2);

        ingestService.ingest(DOC_ID);

        verify(pdfDocumentParser).parse(any(Path.class));
        verifyNoInteractions(docxDocumentParser, documentCleanupService);
        verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 1L);
    }

    @Test
    void docxParserSelectedForDocxFilename() throws Exception {
        stubSingleChildHappyFlow("notes.docx", "kb1/doc1/notes.docx", docxDocumentParser,
                new ParsedDocument(EXTRACTED_TEXT, List.of()), 2);

        ingestService.ingest(DOC_ID);

        verify(docxDocumentParser).parse(any(Path.class));
        verifyNoInteractions(pdfDocumentParser, documentCleanupService);
        verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 1L);
    }

    @Test
    void parseWarningsDoNotFailIngest() throws Exception {
        stubSingleChildHappyFlow("manual.pdf", "kb1/doc1/manual.pdf", pdfDocumentParser,
                new ParsedDocument(EXTRACTED_TEXT, List.of("page 2: no extractable text")), 2);

        ingestService.ingest(DOC_ID);

        verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 1L);
        verifyNoInteractions(documentCleanupService);
    }

    @Test
    void missingDocumentRecordReturnsWithoutSideEffects() {
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.empty());

        ingestService.ingest(DOC_ID);

        verify(documentRepository, never()).transitionStatus(anyString(), anyString(), anyString());
        verify(documentRepository, never()).transitionStatusWithChunkCount(anyString(), anyString(), anyString(),
                anyLong());
        verifyNoInteractions(pgChunkRepository, pgChunkDeletionRepository, documentCleanupService,
                pdfDocumentParser, docxDocumentParser, textChunker, embeddingClient, luceneBm25Index, bm25IndexCleaner);
    }

    @Test
    void concurrentChangeBeforeParsingReturnsSilently() {
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(0);

        ingestService.ingest(DOC_ID);

        verify(documentRepository, never()).transitionStatus(DOC_ID, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING);
        verifyNoInteractions(pdfDocumentParser, docxDocumentParser, textChunker, pgChunkRepository,
                pgChunkDeletionRepository, documentCleanupService, embeddingClient, luceneBm25Index, bm25IndexCleaner);
    }

    @Test
    void concurrentChangeBeforeChunkingReturnsSilently() throws Exception {
        createStoredFile("kb1/doc1/manual.pdf");
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);
        when(pdfDocumentParser.parse(any(Path.class))).thenReturn(new ParsedDocument(EXTRACTED_TEXT, List.of()));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING)).thenReturn(0);

        ingestService.ingest(DOC_ID);

        verify(pdfDocumentParser).parse(any(Path.class));
        verifyNoInteractions(textChunker, pgChunkRepository, pgChunkDeletionRepository, documentCleanupService,
                embeddingClient, luceneBm25Index, bm25IndexCleaner);
    }

    @Test
    void concurrentChangeBeforeEmbeddingDeletesChunksAndReturns() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        when(documentRepository.transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_CHUNKING,
                DocumentRepository.STATUS_EMBEDDING, 3)).thenReturn(0);

        ingestService.ingest(DOC_ID);

        verify(pgChunkDeletionRepository).deleteByDocId(DOC_ID);
        verifyNoInteractions(embeddingClient, luceneBm25Index, bm25IndexCleaner, documentCleanupService);
        verify(documentRepository, never()).transitionStatusWithChunkCount(DOC_ID,
                DocumentRepository.STATUS_EMBEDDING, DocumentRepository.STATUS_READY, 3);
    }

    @Test
    void concurrentChangeBeforeReadyDeletesChunksAndBm25AndReturns() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 1)), 1);
        stubEmbeddingBatches(List.of(ref("c0", "child-0")), 2);
        when(pgChunkRepository.countUnembeddedChildren(DOC_ID)).thenReturn(0L);
        when(pgChunkRepository.countChildrenByDocId(DOC_ID)).thenReturn(1L);
        when(pgChunkRepository.findChildChunksForIndex(DOC_ID)).thenReturn(indexRows(1));
        when(documentRepository.transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 1)).thenReturn(0);

        ingestService.ingest(DOC_ID);

        verify(luceneBm25Index).indexChunks(anyList());
        verify(pgChunkDeletionRepository).deleteByDocId(DOC_ID);
        verify(bm25IndexCleaner).removeByDocId(DOC_ID);
        verifyNoInteractions(documentCleanupService);
    }

    @Test
    void missingStoredFileTriggersFailureCleanup() {
        when(documentRepository.findById(DOC_ID))
                .thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/missing.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Stored file is missing"));
        verifyNoInteractions(pdfDocumentParser, docxDocumentParser, textChunker, pgChunkRepository, luceneBm25Index);
    }

    @Test
    void pathTraversalStoragePathIsRejected() {
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "../outside.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Invalid storage path"));
        verifyNoInteractions(pdfDocumentParser, docxDocumentParser, textChunker);
    }

    @Test
    void unsupportedFileTypeTriggersFailureCleanup() throws Exception {
        createStoredFile("kb1/doc1/notes.txt");
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("notes.txt", "kb1/doc1/notes.txt")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Unsupported file type"));
        verifyNoInteractions(pdfDocumentParser, docxDocumentParser, textChunker);
    }

    @Test
    void blankExtractedTextTriggersFailureCleanup() throws Exception {
        createStoredFile("kb1/doc1/manual.pdf");
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);
        when(pdfDocumentParser.parse(any(Path.class))).thenReturn(new ParsedDocument("  \n ", List.of()));

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("No extractable text"));
        verifyNoInteractions(textChunker, pgChunkRepository, luceneBm25Index);
    }

    @Test
    void emptyChunksTriggerFailureCleanup() throws Exception {
        createStoredFile("kb1/doc1/manual.pdf");
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PARSING,
                DocumentRepository.STATUS_CHUNKING)).thenReturn(1);
        when(pdfDocumentParser.parse(any(Path.class))).thenReturn(new ParsedDocument(EXTRACTED_TEXT, List.of()));
        when(textChunker.chunk(EXTRACTED_TEXT)).thenReturn(List.of());

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("No chunks produced"));
        verifyNoInteractions(pgChunkRepository, embeddingClient, luceneBm25Index);
    }

    @Test
    void parserExceptionIsCaughtAndCleanedUp() throws Exception {
        createStoredFile("kb1/doc1/manual.pdf");
        when(documentRepository.findById(DOC_ID)).thenReturn(Optional.of(record("manual.pdf", "kb1/doc1/manual.pdf")));
        when(documentRepository.transitionStatus(DOC_ID, DocumentRepository.STATUS_PENDING,
                DocumentRepository.STATUS_PARSING)).thenReturn(1);
        when(pdfDocumentParser.parse(any(Path.class))).thenThrow(new IOException("corrupt pdf"));

        assertDoesNotThrow(() -> ingestService.ingest(DOC_ID));

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("corrupt pdf"));
        verifyNoInteractions(textChunker, pgChunkRepository, luceneBm25Index);
    }

    @Test
    void embeddingCountMismatchTriggersFailureCleanup() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        when(pgChunkRepository.findUnembeddedChildren(DOC_ID, 2))
                .thenReturn(List.of(ref("c0", "child-0"), ref("c1", "child-1")));
        when(embeddingClient.embedBatch(anyList())).thenReturn(vectors(1));

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Embedding count mismatch"));
        verify(pgChunkRepository, never()).updateEmbeddings(anyList(), anyList());
        verifyNoInteractions(luceneBm25Index);
        verify(documentRepository, never()).transitionStatusWithChunkCount(DOC_ID,
                DocumentRepository.STATUS_EMBEDDING, DocumentRepository.STATUS_READY, 3);
    }

    @Test
    void embeddingDimensionMismatchTriggersFailureCleanup() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        when(pgChunkRepository.findUnembeddedChildren(DOC_ID, 2))
                .thenReturn(List.of(ref("c0", "child-0"), ref("c1", "child-1")));
        when(embeddingClient.embedBatch(anyList())).thenAnswer(invocation -> {
            int count = ((List<?>) invocation.getArgument(0)).size();
            List<float[]> wrongDimension = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                wrongDimension.add(new float[512]);
            }
            return wrongDimension;
        });

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Embedding dimension mismatch"));
        verify(pgChunkRepository, never()).updateEmbeddings(anyList(), anyList());
        verifyNoInteractions(luceneBm25Index);
    }

    @Test
    void embeddingExceptionTriggersFailureCleanup() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        when(pgChunkRepository.findUnembeddedChildren(DOC_ID, 2))
                .thenReturn(List.of(ref("c0", "child-0"), ref("c1", "child-1")));
        when(embeddingClient.embedBatch(anyList())).thenThrow(new RuntimeException("embedding down"));

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("embedding down"));
        verify(pgChunkRepository, never()).updateEmbeddings(anyList(), anyList());
        verifyNoInteractions(luceneBm25Index);
    }

    @Test
    void embeddingVerificationFailsWhenUnembeddedRemain() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        stubEmbeddingBatches(List.of(ref("c0", "child-0"), ref("c1", "child-1"), ref("c2", "child-2")), 2);
        when(pgChunkRepository.countUnembeddedChildren(DOC_ID)).thenReturn(1L);
        when(pgChunkRepository.countChildrenByDocId(DOC_ID)).thenReturn(3L);

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Embedding verification failed"));
        verify(pgChunkRepository, never()).findChildChunksForIndex(DOC_ID);
        verifyNoInteractions(luceneBm25Index);
        verify(documentRepository, never()).transitionStatusWithChunkCount(DOC_ID,
                DocumentRepository.STATUS_EMBEDDING, DocumentRepository.STATUS_READY, 3);
    }

    @Test
    void embeddingVerificationFailsWhenChildCountDiffersFromExpected() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        stubEmbeddingBatches(List.of(ref("c0", "child-0"), ref("c1", "child-1"), ref("c2", "child-2")), 2);
        when(pgChunkRepository.countUnembeddedChildren(DOC_ID)).thenReturn(0L);
        when(pgChunkRepository.countChildrenByDocId(DOC_ID)).thenReturn(2L);

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("Embedding verification failed"));
        verify(pgChunkRepository, never()).findChildChunksForIndex(DOC_ID);
        verifyNoInteractions(luceneBm25Index);
    }

    @Test
    void bm25RowCountMismatchTriggersFailureCleanup() throws Exception {
        stubIngestUntilEmbedding(List.of(parent(0, 2), parent(1, 1)), 3);
        stubEmbeddingBatches(List.of(ref("c0", "child-0"), ref("c1", "child-1"), ref("c2", "child-2")), 2);
        when(pgChunkRepository.countUnembeddedChildren(DOC_ID)).thenReturn(0L);
        when(pgChunkRepository.countChildrenByDocId(DOC_ID)).thenReturn(3L);
        when(pgChunkRepository.findChildChunksForIndex(DOC_ID)).thenReturn(indexRows(2));

        ingestService.ingest(DOC_ID);

        verify(documentCleanupService).failAndCleanup(eq(DOC_ID), contains("BM25 index row count mismatch"));
        verify(luceneBm25Index, never()).indexChunks(anyList());
        verify(documentRepository, never()).transitionStatusWithChunkCount(DOC_ID,
                DocumentRepository.STATUS_EMBEDDING, DocumentRepository.STATUS_READY, 3);
    }

    @Test
    void embeddingBatchSizeAtLeastOne() throws Exception {
        stubSingleChildHappyFlow("manual.pdf", "kb1/doc1/manual.pdf", pdfDocumentParser,
                new ParsedDocument(EXTRACTED_TEXT, List.of()), 0);

        ingestService.ingest(DOC_ID);

        verify(pgChunkRepository, times(2)).findUnembeddedChildren(DOC_ID, 1);
        verify(documentRepository).transitionStatusWithChunkCount(DOC_ID, DocumentRepository.STATUS_EMBEDDING,
                DocumentRepository.STATUS_READY, 1L);
        verifyNoInteractions(documentCleanupService);
    }
}
