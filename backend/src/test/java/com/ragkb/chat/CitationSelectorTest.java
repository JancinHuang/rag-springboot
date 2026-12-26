package com.ragkb.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.dto.ChatCitation;
import com.ragkb.dto.DocumentRecord;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.repository.DocumentRepository;

@ExtendWith(MockitoExtension.class)
class CitationSelectorTest {

    @Mock
    private LlmClient llmClient;
    @Mock
    private DocumentRepository documentRepository;

    private CitationSelector selector() {
        return new CitationSelector(llmClient, documentRepository);
    }

    private static RetrievalResult result(String docId, String content) {
        RetrievalResult result = new RetrievalResult();
        result.setDocId(docId);
        result.setParentId("p-" + docId);
        result.setChunkIndex(0);
        result.setRank(1);
        result.setContent(content);
        return result;
    }

    private static ChatCitation citation(String docId, int rank) {
        return new ChatCitation("p-" + docId, 0, docId, rank, 0.9);
    }

    private static DocumentRecord document(String id, String filename) {
        DocumentRecord record = new DocumentRecord();
        record.setId(id);
        record.setFilename(filename);
        return record;
    }

    @Test
    void singleDocumentKeepsAllCandidatesWithoutLlmCall() {
        List<ChatCitation> candidates = List.of(citation("doc-a", 1), citation("doc-a", 2));

        List<ChatCitation> selected = selector().selectUsed(
                "question", "answer", List.of(result("doc-a", "content")), candidates);

        assertEquals(candidates, selected);
        verifyNoInteractions(llmClient, documentRepository);
    }

    @Test
    void multiDocumentKeepsOnlySelectedDocuments() {
        when(documentRepository.findById("doc-a"))
                .thenReturn(Optional.of(document("doc-a", "a.pdf")));
        when(documentRepository.findById("doc-b"))
                .thenReturn(Optional.of(document("doc-b", "b.pdf")));
        when(llmClient.complete(anyString(), anyString())).thenReturn("```json\n[2]\n```");

        List<ChatCitation> candidates = List.of(
                citation("doc-a", 1), citation("doc-b", 2), citation("doc-a", 3), citation("doc-b", 4));
        List<ChatCitation> selected = selector().selectUsed(
                "question", "answer that used b.pdf",
                List.of(result("doc-a", "alpha"), result("doc-b", "beta")), candidates);

        assertEquals(List.of("doc-b:2", "doc-b:4"), describe(selected));
        verify(llmClient).complete(anyString(), anyString());
    }

    @Test
    void explicitEmptySelectionShowsNoSources() {
        when(documentRepository.findById("doc-a"))
                .thenReturn(Optional.of(document("doc-a", "a.pdf")));
        when(documentRepository.findById("doc-b"))
                .thenReturn(Optional.of(document("doc-b", "b.pdf")));
        when(llmClient.complete(anyString(), anyString())).thenReturn("[]");

        List<ChatCitation> selected = selector().selectUsed(
                "question", "insufficient references",
                List.of(result("doc-a", "alpha"), result("doc-b", "beta")),
                List.of(citation("doc-a", 1), citation("doc-b", 2)));

        assertTrue(selected.isEmpty());
    }

    @Test
    void unusableLlmOutputFallsBackToTopRankedDocument() {
        when(documentRepository.findById("doc-a"))
                .thenReturn(Optional.of(document("doc-a", "a.pdf")));
        when(documentRepository.findById("doc-b"))
                .thenReturn(Optional.of(document("doc-b", "b.pdf")));
        when(llmClient.complete(anyString(), anyString())).thenThrow(new LlmException(504, "timeout"));

        List<ChatCitation> candidates = List.of(citation("doc-a", 1), citation("doc-b", 2));
        List<ChatCitation> selected = selector().selectUsed(
                "question", "answer", List.of(result("doc-a", "alpha"), result("doc-b", "beta")),
                candidates);

        assertEquals(List.of("doc-a:1"), describe(selected));
    }

    private static List<String> describe(List<ChatCitation> citations) {
        return citations.stream().map(citation -> citation.getDocId() + ":" + citation.getRank()).toList();
    }
}
