package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.dto.SampleQuestionRequest;
import com.ragkb.dto.SampleQuestionResponse;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.SampleQuestionRepository;

@ExtendWith(MockitoExtension.class)
class SampleQuestionServiceTest {

    @Mock
    private SampleQuestionRepository sampleQuestionRepository;
    @Mock
    private KnowledgeBaseRepository knowledgeBaseRepository;
    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private SampleQuestionService sampleQuestionService;

    @Test
    void createTrimsQuestionAndDefaultsSortOrder() {
        when(knowledgeBaseRepository.existsById("kb1")).thenReturn(true);
        SampleQuestionResponse saved = new SampleQuestionResponse();
        saved.setId("q1");
        saved.setKbId("kb1");
        saved.setQuestion("ESP32 有哪些低功耗模式？");
        saved.setSortOrder(0);
        when(sampleQuestionRepository.findById(anyString())).thenReturn(Optional.of(saved));

        SampleQuestionRequest request = new SampleQuestionRequest();
        request.setKbId(" kb1 ");
        request.setQuestion("  ESP32 有哪些低功耗模式？  ");

        sampleQuestionService.create(request);

        verify(sampleQuestionRepository).insert(anyString(), eq("kb1"),
                eq("ESP32 有哪些低功耗模式？"), eq(0));
    }

    @Test
    void createValidatesQuestionKbAndSortOrder() {
        when(knowledgeBaseRepository.existsById("kb1")).thenReturn(true);

        SampleQuestionRequest blank = new SampleQuestionRequest();
        blank.setKbId("kb1");
        blank.setQuestion("   ");
        assertThrows(IllegalArgumentException.class, () -> sampleQuestionService.create(blank));

        SampleQuestionRequest tooLong = new SampleQuestionRequest();
        tooLong.setKbId("kb1");
        tooLong.setQuestion("a".repeat(501));
        assertThrows(IllegalArgumentException.class, () -> sampleQuestionService.create(tooLong));

        SampleQuestionRequest unknownKb = new SampleQuestionRequest();
        unknownKb.setKbId("missing");
        unknownKb.setQuestion("Q");
        when(knowledgeBaseRepository.existsById("missing")).thenReturn(false);
        assertThrows(NotFoundException.class, () -> sampleQuestionService.create(unknownKb));

        SampleQuestionRequest negativeOrder = new SampleQuestionRequest();
        negativeOrder.setKbId("kb1");
        negativeOrder.setQuestion("Q");
        negativeOrder.setSortOrder(-1);
        assertThrows(IllegalArgumentException.class, () -> sampleQuestionService.create(negativeOrder));
        verify(sampleQuestionRepository, never()).insert(anyString(), anyString(), anyString(), eq(-1));
    }

    @Test
    void updateKeepsExistingValuesWhenFieldsAreNull() {
        SampleQuestionResponse existing = new SampleQuestionResponse();
        existing.setId("q1");
        existing.setKbId("kb1");
        existing.setQuestion("old");
        existing.setSortOrder(5);
        when(sampleQuestionRepository.findById("q1")).thenReturn(Optional.of(existing));

        SampleQuestionRequest request = new SampleQuestionRequest();
        request.setSortOrder(2);

        sampleQuestionService.update("q1", request);

        verify(sampleQuestionRepository).update("q1", "kb1", "old", 2);
    }

    @Test
    void updateAndDeleteUnknownQuestionThrowNotFound() {
        when(sampleQuestionRepository.findById("missing")).thenReturn(Optional.empty());

        SampleQuestionRequest request = new SampleQuestionRequest();
        request.setQuestion("Q");
        assertThrows(NotFoundException.class, () -> sampleQuestionService.update("missing", request));
        assertThrows(NotFoundException.class, () -> sampleQuestionService.delete("missing"));
        verify(sampleQuestionRepository, never()).deleteById("missing");
    }

    @Test
    void listForKbValidatesKnowledgeBase() {
        when(knowledgeBaseRepository.existsById("kb1")).thenReturn(true);
        when(sampleQuestionRepository.findByKbId("kb1")).thenReturn(List.of());
        sampleQuestionService.listForKb(" kb1 ");

        verify(sampleQuestionRepository).findByKbId("kb1");
        assertThrows(IllegalArgumentException.class, () -> sampleQuestionService.listForKb(" "));
        when(knowledgeBaseRepository.existsById("missing")).thenReturn(false);
        assertThrows(NotFoundException.class, () -> sampleQuestionService.listForKb("missing"));
    }
}
