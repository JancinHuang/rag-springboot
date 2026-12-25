package com.ragkb.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.dto.RetrievalLogDetail;
import com.ragkb.dto.RetrievalLogSummary;
import com.ragkb.service.RetrievalLogService;

@RestController
@RequestMapping("/api/v1/retrieval-logs")
public class RetrievalLogController {

    private final RetrievalLogService retrievalLogService;

    public RetrievalLogController(RetrievalLogService retrievalLogService) {
        this.retrievalLogService = retrievalLogService;
    }

    @GetMapping
    public ApiResponse<PageResponse<RetrievalLogSummary>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) String kbId,
            @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(retrievalLogService.list(page, size, mode, kbId, keyword));
    }

    @GetMapping("/{id}")
    public ApiResponse<RetrievalLogDetail> detail(@PathVariable String id) {
        return ApiResponse.ok(retrievalLogService.detail(id));
    }
}
