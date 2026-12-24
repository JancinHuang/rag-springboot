package com.ragkb.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.RetrievalResponse;
import com.ragkb.dto.RetrievalSearchRequest;
import com.ragkb.service.RetrievalService;

@RestController
@RequestMapping("/api/v1/retrieval")
public class RetrievalController {

    private final RetrievalService retrievalService;

    public RetrievalController(RetrievalService retrievalService) {
        this.retrievalService = retrievalService;
    }

    @PostMapping("/search")
    public ApiResponse<RetrievalResponse> search(@RequestBody RetrievalSearchRequest request) {
        return ApiResponse.ok(retrievalService.search(request));
    }
}
