package com.ragkb.service;

import org.springframework.stereotype.Service;

import com.ragkb.dto.FeedbackRecordResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.FeedbackRepository;

/**
 * Admin review of answer feedback (UP/DOWN) stored on chat_message.feedback.
 */
@Service
public class FeedbackService {

    private static final int MAX_PAGE_SIZE = 100;

    private final FeedbackRepository feedbackRepository;

    public FeedbackService(FeedbackRepository feedbackRepository) {
        this.feedbackRepository = feedbackRepository;
    }

    public PageResponse<FeedbackRecordResponse> list(int page, int size, String rating) {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String filter = null;
        if (rating != null && !rating.trim().isEmpty()) {
            String candidate = rating.trim();
            if (!"UP".equals(candidate) && !"DOWN".equals(candidate)) {
                throw new IllegalArgumentException("rating must be UP or DOWN");
            }
            filter = candidate;
        }
        return feedbackRepository.findPage(page, size, filter);
    }
}
