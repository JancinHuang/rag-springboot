package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.dto.FeedbackRecordResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.FeedbackRepository;

@ExtendWith(MockitoExtension.class)
class FeedbackServiceTest {

    @Mock
    private FeedbackRepository feedbackRepository;

    @InjectMocks
    private FeedbackService feedbackService;

    @Test
    void listValidatesPageSizeAndRating() {
        assertThrows(IllegalArgumentException.class,
                () -> feedbackService.list(0, 20, null));
        assertThrows(IllegalArgumentException.class,
                () -> feedbackService.list(1, 101, null));
        assertThrows(IllegalArgumentException.class,
                () -> feedbackService.list(1, 20, "MAYBE"));
    }

    @Test
    void listNormalizesEmptyRatingToNoFilterAndDelegates() {
        PageResponse<FeedbackRecordResponse> page = new PageResponse<>(1, 20, 0, List.of());
        when(feedbackRepository.findPage(1, 20, null)).thenReturn(page);

        PageResponse<FeedbackRecordResponse> result = feedbackService.list(1, 20, "  ");

        assertEquals(page, result);
        verify(feedbackRepository).findPage(1, 20, null);
    }

    @Test
    void listPassesTrimmedRatingFilter() {
        PageResponse<FeedbackRecordResponse> page = new PageResponse<>(2, 10, 15, List.of());
        when(feedbackRepository.findPage(2, 10, "DOWN")).thenReturn(page);

        assertEquals(page, feedbackService.list(2, 10, " DOWN "));
        verify(feedbackRepository).findPage(2, 10, "DOWN");
    }
}
