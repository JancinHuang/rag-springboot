package com.ragkb.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
import com.ragkb.security.AuthenticatedUser;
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
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(conversationService.list(userId(user), page, size));
    }

    @GetMapping("/{sessionId}/messages")
    public ApiResponse<List<MessageResponse>> messages(@PathVariable String sessionId,
                                                       @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(conversationService.messages(userId(user), sessionId));
    }

    @DeleteMapping("/{sessionId}")
    public ApiResponse<Void> delete(@PathVariable String sessionId,
                                    @AuthenticationPrincipal AuthenticatedUser user) {
        conversationService.delete(userId(user), sessionId);
        return ApiResponse.ok(null);
    }

    @PutMapping("/{sessionId}")
    public ApiResponse<Void> rename(@PathVariable String sessionId,
                                    @RequestBody ConversationRenameRequest request,
                                    @AuthenticationPrincipal AuthenticatedUser user) {
        conversationService.rename(userId(user), sessionId, request == null ? null : request.getTitle());
        return ApiResponse.ok(null);
    }

    private String userId(AuthenticatedUser user) {
        return user == null ? null : user.id();
    }
}
