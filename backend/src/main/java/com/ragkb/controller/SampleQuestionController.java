package com.ragkb.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.SampleQuestionRequest;
import com.ragkb.dto.SampleQuestionResponse;
import com.ragkb.service.SampleQuestionService;

@RestController
@RequestMapping("/api/v1")
public class SampleQuestionController {

    private final SampleQuestionService sampleQuestionService;

    public SampleQuestionController(SampleQuestionService sampleQuestionService) {
        this.sampleQuestionService = sampleQuestionService;
    }

    /** Admin list: all sample questions or filtered by kbId. */
    @GetMapping("/sample-questions")
    public ApiResponse<List<SampleQuestionResponse>> list(@RequestParam(required = false) String kbId) {
        return ApiResponse.ok(sampleQuestionService.list(kbId));
    }

    /** Chat welcome screen: sample questions configured for one knowledge base. */
    @GetMapping("/knowledge-bases/{kbId}/sample-questions")
    public ApiResponse<List<SampleQuestionResponse>> listForKb(@PathVariable String kbId) {
        return ApiResponse.ok(sampleQuestionService.listForKb(kbId));
    }

    @PostMapping("/sample-questions")
    public ApiResponse<SampleQuestionResponse> create(@RequestBody SampleQuestionRequest request) {
        return ApiResponse.ok(sampleQuestionService.create(request));
    }

    @PutMapping("/sample-questions/{id}")
    public ApiResponse<SampleQuestionResponse> update(@PathVariable String id,
                                                      @RequestBody SampleQuestionRequest request) {
        return ApiResponse.ok(sampleQuestionService.update(id, request));
    }

    @DeleteMapping("/sample-questions/{id}")
    public ApiResponse<Void> delete(@PathVariable String id) {
        sampleQuestionService.delete(id);
        return ApiResponse.ok(null);
    }
}
