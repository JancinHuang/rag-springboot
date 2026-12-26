package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.dto.MessageFeedbackRequest;
import com.ragkb.repository.ChatMessageRepository;
import com.ragkb.repository.ChatSessionRepository;

@ExtendWith(MockitoExtension.class)
class ConversationServiceTest {

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;
    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private ConversationService conversationService;

    @Test
    void renameTrimsAndUpdatesTitle() {
        when(chatSessionRepository.existsById("s1")).thenReturn(true);

        conversationService.rename("s1", "  New title  ");

        verify(chatSessionRepository).updateTitle("s1", "New title");
    }

    @Test
    void renameUnknownSessionThrowsNotFound() {
        when(chatSessionRepository.existsById("missing")).thenReturn(false);

        assertThrows(NotFoundException.class,
                () -> conversationService.rename("missing", "Title"));
        verify(chatSessionRepository, never()).updateTitle("missing", "Title");
    }

    @Test
    void renameRejectsBlankAndTooLongTitles() {
        when(chatSessionRepository.existsById("s1")).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> conversationService.rename("s1", "   "));
        assertThrows(IllegalArgumentException.class, () -> conversationService.rename("s1", null));
        assertThrows(IllegalArgumentException.class,
                () -> conversationService.rename("s1", "a".repeat(256)));
        verify(chatSessionRepository, never()).updateTitle("s1", "a".repeat(256));
    }

    @Test
    void recordFeedbackAcceptsUpAndDown() {
        when(chatMessageRepository.findFeedbackRows("m1"))
                .thenReturn(Collections.singletonList(null));
        when(chatMessageRepository.updateFeedback("m1", "UP")).thenReturn(1);
        when(chatMessageRepository.updateFeedback("m1", "DOWN")).thenReturn(1);

        MessageFeedbackRequest up = new MessageFeedbackRequest();
        up.setRating("UP");
        MessageFeedbackRequest down = new MessageFeedbackRequest();
        down.setRating("DOWN");

        assertDoesNotThrow(() -> conversationService.recordFeedback("m1", up));
        assertDoesNotThrow(() -> conversationService.recordFeedback("m1", down));
        verify(chatMessageRepository).updateFeedback("m1", "UP");
        verify(chatMessageRepository).updateFeedback("m1", "DOWN");
    }

    @Test
    void recordFeedbackRejectsInvalidRatingBeforeTouchingDatabase() {
        MessageFeedbackRequest bad = new MessageFeedbackRequest();
        bad.setRating("up");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> conversationService.recordFeedback("m1", bad));
        assertEquals("rating must be UP or DOWN", ex.getMessage());
        verify(chatMessageRepository, never()).updateFeedback("m1", "up");
    }

    @Test
    void recordFeedbackUnknownMessageThrowsNotFound() {
        when(chatMessageRepository.findFeedbackRows("missing")).thenReturn(Collections.emptyList());
        MessageFeedbackRequest up = new MessageFeedbackRequest();
        up.setRating("UP");

        assertThrows(NotFoundException.class,
                () -> conversationService.recordFeedback("missing", up));
        verify(chatMessageRepository, never()).updateFeedback("missing", "UP");
    }
}
