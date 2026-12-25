package com.ragkb.controller;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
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
     * ?download=true forces an attachment download. Supports single-range requests
     * (Accept-Ranges: bytes) so PDF viewers can seek large files. Unknown document/file -> 404.
     */
    @GetMapping("/documents/{docId}/file")
    public ResponseEntity<?> file(@PathVariable String docId,
                                  @RequestParam(defaultValue = "false") boolean download,
                                  @RequestHeader(value = HttpHeaders.RANGE, required = false)
                                  String rangeHeader) throws IOException {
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
        long length = file.getSizeBytes();
        FileSystemResource resource = new FileSystemResource(file.getPath());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType);
        headers.set(HttpHeaders.CONTENT_DISPOSITION, disposition.toString());
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");

        if (rangeHeader != null && !rangeHeader.isBlank()) {
            try {
                List<HttpRange> ranges = HttpRange.parseRanges(rangeHeader);
                if (!ranges.isEmpty()) {
                    HttpRange range = ranges.get(0);
                    long start = range.getRangeStart(length);
                    long end = range.getRangeEnd(length);
                    if (start < 0 || start >= length || start > end) {
                        return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + length)
                                .build();
                    }
                    long rangeLength = end - start + 1;
                    InputStream stream = Files.newInputStream(file.getPath());
                    try {
                        skipFully(stream, start);
                    } catch (IOException ex) {
                        stream.close();
                        throw new IllegalStateException("Failed to read document file: " + ex.getMessage(), ex);
                    }
                    headers.set(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + length);
                    headers.setContentLength(rangeLength);
                    return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                            .headers(headers)
                            .body(new InputStreamResource(new BoundedInputStream(stream, rangeLength)));
                }
            } catch (IllegalArgumentException ex) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + length)
                        .build();
            }
        }
        headers.setContentLength(length);
        return ResponseEntity.ok().headers(headers).body(resource);
    }

    private void skipFully(InputStream in, long toSkip) throws IOException {
        long remaining = toSkip;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                if (in.read() < 0) {
                    throw new IOException("Unexpected end of file");
                }
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    /** Limits an input stream to the requested range length. */
    private static final class BoundedInputStream extends FilterInputStream {
        private long remaining;

        private BoundedInputStream(InputStream in, long limit) {
            super(in);
            this.remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int b = super.read();
            if (b >= 0) {
                remaining--;
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int read = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (read > 0) {
                remaining -= read;
            }
            return read;
        }
    }
}
