package com.ragkb.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.FeedbackRecordResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.service.FeedbackService;

@RestController
@RequestMapping("/api/v1/feedback")
public class FeedbackController {

    private final FeedbackService feedbackService;

    public FeedbackController(FeedbackService feedbackService) {
        this.feedbackService = feedbackService;
    }

    @GetMapping
    public ApiResponse<PageResponse<FeedbackRecordResponse>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String rating) {
        return ApiResponse.ok(feedbackService.list(page, size, rating));
    }
}
