package com.ragkb.controller;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.MessageFeedbackRequest;
import com.ragkb.service.ConversationService;

@RestController
@RequestMapping("/api/v1/messages")
public class MessageController {

    private final ConversationService conversationService;

    public MessageController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @PostMapping("/{messageId}/feedback")
    public ApiResponse<Void> feedback(@PathVariable String messageId,
                                      @RequestBody MessageFeedbackRequest request) {
        conversationService.recordFeedback(messageId, request);
        return ApiResponse.ok(null);
    }
}
