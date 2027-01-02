package com.ragkb.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.dto.ConversationResponse;
import com.ragkb.dto.MessageFeedbackRequest;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.ChatMessageRepository;
import com.ragkb.repository.ChatSessionRepository;

@ExtendWith(MockitoExtension.class)
class ConversationServiceTest {

    private static final String USER_ID = "u1";

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private ConversationService conversationService;

    @Test
    void listScopesToCurrentUser() {
        ConversationResponse row = new ConversationResponse();
        row.setId("s1");
        when(chatSessionRepository.countByUserId(USER_ID)).thenReturn(1L);
        when(chatSessionRepository.findAllByUserId(USER_ID, 20, 0)).thenReturn(List.of(row));

        PageResponse<ConversationResponse> page = conversationService.list(USER_ID, 1, 20);

        assertEquals(1L, page.getTotal());
        assertEquals(List.of(row), page.getItems());
        verify(chatSessionRepository).countByUserId(USER_ID);
        verify(chatSessionRepository).findAllByUserId(USER_ID, 20, 0);
    }

    @Test
    void messagesForForeignOrUnknownSessionThrowsNotFound() {
        when(chatSessionRepository.existsByIdAndUserId("other", USER_ID)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> conversationService.messages(USER_ID, "other"));
        verify(chatMessageRepository, never()).findMessagesBySessionId("other");
    }

    @Test
    void renameTrimsAndUpdatesTitle() {
        when(chatSessionRepository.existsByIdAndUserId("s1", USER_ID)).thenReturn(true);

        conversationService.rename(USER_ID, "s1", "  New title  ");

        verify(chatSessionRepository).updateTitle("s1", "New title");
    }

    @Test
    void renameUnknownOrForeignSessionThrowsNotFound() {
        when(chatSessionRepository.existsByIdAndUserId("missing", USER_ID)).thenReturn(false);

        assertThrows(NotFoundException.class,
                () -> conversationService.rename(USER_ID, "missing", "Title"));
        verify(chatSessionRepository, never()).updateTitle("missing", "Title");
    }

    @Test
    void renameRejectsBlankAndTooLongTitles() {
        when(chatSessionRepository.existsByIdAndUserId("s1", USER_ID)).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> conversationService.rename(USER_ID, "s1", "   "));
        assertThrows(IllegalArgumentException.class, () -> conversationService.rename(USER_ID, "s1", null));
        assertThrows(IllegalArgumentException.class,
                () -> conversationService.rename(USER_ID, "s1", "a".repeat(256)));
        verify(chatSessionRepository, never()).updateTitle("s1", "a".repeat(256));
    }

    @Test
    void deleteForeignSessionThrowsNotFound() {
        when(chatSessionRepository.existsByIdAndUserId("other", USER_ID)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> conversationService.delete(USER_ID, "other"));
        verify(chatSessionRepository, never()).deleteById("other");
    }

    @Test
    void recordFeedbackAcceptsUpAndDown() {
        when(chatMessageRepository.findFeedbackRowsForUser("m1", USER_ID))
                .thenReturn(Collections.singletonList(null));
        when(chatMessageRepository.updateFeedback("m1", "UP")).thenReturn(1);
        when(chatMessageRepository.updateFeedback("m1", "DOWN")).thenReturn(1);

        MessageFeedbackRequest up = new MessageFeedbackRequest();
        up.setRating("UP");
        MessageFeedbackRequest down = new MessageFeedbackRequest();
        down.setRating("DOWN");

        assertDoesNotThrow(() -> conversationService.recordFeedback(USER_ID, "m1", up));
        assertDoesNotThrow(() -> conversationService.recordFeedback(USER_ID, "m1", down));
        verify(chatMessageRepository).updateFeedback("m1", "UP");
        verify(chatMessageRepository).updateFeedback("m1", "DOWN");
    }

    @Test
    void recordFeedbackRejectsInvalidRatingBeforeTouchingDatabase() {
        MessageFeedbackRequest bad = new MessageFeedbackRequest();
        bad.setRating("up");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> conversationService.recordFeedback(USER_ID, "m1", bad));
        assertEquals("rating must be UP or DOWN", ex.getMessage());
        verify(chatMessageRepository, never()).findFeedbackRowsForUser(anyString(), anyString());
        verify(chatMessageRepository, never()).updateFeedback(anyString(), anyString());
    }

    @Test
    void recordFeedbackUnknownOrForeignMessageThrowsNotFound() {
        when(chatMessageRepository.findFeedbackRowsForUser("missing", USER_ID))
                .thenReturn(Collections.emptyList());
        MessageFeedbackRequest up = new MessageFeedbackRequest();
        up.setRating("UP");

        assertThrows(NotFoundException.class,
                () -> conversationService.recordFeedback(USER_ID, "missing", up));
        verify(chatMessageRepository, never()).updateFeedback("missing", "UP");
    }

    @Test
    void listRejectsInvalidPaging() {
        assertThrows(IllegalArgumentException.class, () -> conversationService.list(USER_ID, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> conversationService.list(USER_ID, 1, 101));
        verify(chatSessionRepository, never()).countByUserId(anyString());
    }

    @Test
    void blankUserIdIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> conversationService.list(" ", 1, 20));
        assertThrows(IllegalArgumentException.class, () -> conversationService.messages(null, "s1"));
    }
}
