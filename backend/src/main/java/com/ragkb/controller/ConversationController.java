package com.ragkb.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.ConversationRenameRequest;
import com.ragkb.dto.ConversationResponse;
import com.ragkb.dto.MessageResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.service.ConversationService;

@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {

    private final ConversationService conversationService;

    public ConversationController(ConversationService conversationService) {
        this.conversationService = conversationService;
    }

    @GetMapping
    public ApiResponse<PageResponse<ConversationResponse>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(conversationService.list(page, size));
    }

    @GetMapping("/{sessionId}/messages")
    public ApiResponse<List<MessageResponse>> messages(@PathVariable String sessionId) {
        return ApiResponse.ok(conversationService.messages(sessionId));
    }

    @DeleteMapping("/{sessionId}")
    public ApiResponse<Void> delete(@PathVariable String sessionId) {
        conversationService.delete(sessionId);
        return ApiResponse.ok(null);
    }

    @PutMapping("/{sessionId}")
    public ApiResponse<Void> rename(@PathVariable String sessionId,
                                    @RequestBody ConversationRenameRequest request) {
        conversationService.rename(sessionId, request == null ? null : request.getTitle());
        return ApiResponse.ok(null);
    }
}
