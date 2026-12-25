package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.dto.PageResponse;
import com.ragkb.dto.ParentChunkContent;
import com.ragkb.dto.RetrievalLogDetail;
import com.ragkb.dto.RetrievalLogItemResponse;
import com.ragkb.dto.RetrievalLogSummary;
import com.ragkb.repository.PgChunkRepository;
import com.ragkb.repository.RetrievalLogRepository;

@ExtendWith(MockitoExtension.class)
class RetrievalLogServiceTest {

    @Mock
    private RetrievalLogRepository retrievalLogRepository;

    @Mock
    private PgChunkRepository pgChunkRepository;

    @InjectMocks
    private RetrievalLogService retrievalLogService;

    @Test
    void listValidatesPageSizeAndMode() {
        assertThrows(IllegalArgumentException.class,
                () -> retrievalLogService.list(0, 20, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> retrievalLogService.list(1, 101, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> retrievalLogService.list(1, 20, "INVALID", null, null));
    }

    @Test
    void listNormalizesFiltersAndDelegates() {
        PageResponse<RetrievalLogSummary> page = new PageResponse<>(1, 20, 0, List.of());
        when(retrievalLogRepository.findPage(1, 20, RetrievalMode.BM25, "kb1", "esp32"))
                .thenReturn(page);

        PageResponse<RetrievalLogSummary> result =
                retrievalLogService.list(1, 20, " BM25 ", " kb1 ", " esp32 ");

        assertEquals(page, result);
        verify(retrievalLogRepository).findPage(1, 20, RetrievalMode.BM25, "kb1", "esp32");
    }

    @Test
    void detailRejectsNonNumericAndUnknownIds() {
        assertThrows(IllegalArgumentException.class, () -> retrievalLogService.detail("abc"));
        when(retrievalLogRepository.findDetailById(999L)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> retrievalLogService.detail("999"));
    }

    @Test
    void detailEnrichesItemsFromParentChunks() {
        RetrievalLogItemResponse known = new RetrievalLogItemResponse();
        known.setRank(1);
        known.setParentId("p1");
        known.setChunkIndex(2);
        known.setDocId("d1");
        known.setScore(0.9);
        RetrievalLogItemResponse deleted = new RetrievalLogItemResponse();
        deleted.setRank(2);
        deleted.setParentId("p2");
        deleted.setChunkIndex(0);
        deleted.setDocId("d1");
        deleted.setScore(0.5);

        RetrievalLogDetail detail = new RetrievalLogDetail();
        detail.setId(42L);
        detail.setItems(List.of(known, deleted));

        when(retrievalLogRepository.findDetailById(42L)).thenReturn(Optional.of(detail));
        when(pgChunkRepository.findParentContentsByIds(any()))
                .thenReturn(Map.of("p1", new ParentChunkContent(7, "full parent text")));

        RetrievalLogDetail result = retrievalLogService.detail("42");

        assertEquals(7, result.getItems().get(0).getParentIndex());
        assertEquals("full parent text", result.getItems().get(0).getContent());
        assertNull(result.getItems().get(1).getParentIndex());
        assertNull(result.getItems().get(1).getContent());
        verify(pgChunkRepository).findParentContentsByIds(eq(List.of("p1", "p2")));
    }
}
