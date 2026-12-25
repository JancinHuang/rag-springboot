package com.ragkb.controller;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.DocumentChunkResponse;
import com.ragkb.dto.DocumentFile;
import com.ragkb.dto.DocumentResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.service.DocumentService;

@RestController
@RequestMapping("/api/v1")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping("/knowledge-bases/{kbId}/documents")
    public ApiResponse<PageResponse<DocumentResponse>> list(
            @PathVariable String kbId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(documentService.list(kbId, page, size));
    }

    @PostMapping("/knowledge-bases/{kbId}/documents")
    public ResponseEntity<ApiResponse<DocumentResponse>> upload(
            @PathVariable String kbId,
            @RequestParam("file") MultipartFile file) {
        DocumentResponse created = documentService.upload(kbId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @GetMapping("/documents/{docId}")
    public ApiResponse<DocumentResponse> get(@PathVariable String docId) {
        return ApiResponse.ok(documentService.get(docId));
    }

    @DeleteMapping("/documents/{docId}")
    public ApiResponse<Void> delete(@PathVariable String docId) {
        documentService.delete(docId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/documents/{docId}/chunks")
    public ApiResponse<List<DocumentChunkResponse>> chunks(@PathVariable String docId) {
        return ApiResponse.ok(documentService.listChunks(docId));
    }

    /**
     * Streams the original uploaded file. Default is inline (browser PDF viewer);
     * ?download=true forces an attachment download. Unknown document/file -> 404.
     */
    @GetMapping("/documents/{docId}/file")
    public ResponseEntity<Resource> file(@PathVariable String docId,
                                         @RequestParam(defaultValue = "false") boolean download) {
        DocumentFile file = documentService.getFile(docId);
        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(file.getMimeType());
        } catch (Exception ex) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        ContentDisposition disposition = (download
                ? ContentDisposition.attachment()
                : ContentDisposition.inline())
                .filename(file.getFilename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .contentLength(file.getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(new FileSystemResource(file.getPath()));
    }
}
