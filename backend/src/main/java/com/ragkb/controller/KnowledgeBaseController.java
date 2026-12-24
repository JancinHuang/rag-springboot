package com.ragkb.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.KnowledgeBaseCreateRequest;
import com.ragkb.dto.KnowledgeBaseResponse;
import com.ragkb.dto.KnowledgeBaseUpdateRequest;
import com.ragkb.service.KnowledgeBaseService;

@RestController
@RequestMapping("/api/v1/knowledge-bases")
public class KnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;

    public KnowledgeBaseController(KnowledgeBaseService knowledgeBaseService) {
        this.knowledgeBaseService = knowledgeBaseService;
    }

    @GetMapping
    public ApiResponse<List<KnowledgeBaseResponse>> list() {
        return ApiResponse.ok(knowledgeBaseService.list());
    }

    @PostMapping
    public ResponseEntity<ApiResponse<KnowledgeBaseResponse>> create(
            @RequestBody KnowledgeBaseCreateRequest request) {
        KnowledgeBaseResponse created = knowledgeBaseService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @GetMapping("/{kbId}")
    public ApiResponse<KnowledgeBaseResponse> get(@PathVariable String kbId) {
        return ApiResponse.ok(knowledgeBaseService.get(kbId));
    }

    @PutMapping("/{kbId}")
    public ApiResponse<KnowledgeBaseResponse> update(@PathVariable String kbId,
                                                     @RequestBody KnowledgeBaseUpdateRequest request) {
        return ApiResponse.ok(knowledgeBaseService.update(kbId, request));
    }

    @DeleteMapping("/{kbId}")
    public ApiResponse<Void> delete(@PathVariable String kbId) {
        knowledgeBaseService.delete(kbId);
        return ApiResponse.ok(null);
    }
}
