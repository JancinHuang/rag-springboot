package com.ragkb.service;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.dto.PageResponse;
import com.ragkb.dto.ParentChunkContent;
import com.ragkb.dto.RetrievalLogDetail;
import com.ragkb.dto.RetrievalLogItemResponse;
import com.ragkb.dto.RetrievalLogSummary;
import com.ragkb.repository.PgChunkRepository;
import com.ragkb.repository.RetrievalLogRepository;

/**
 * Read-only access to retrieval_log / retrieval_log_item (admin retrieval logs page).
 */
@Service
public class RetrievalLogService {

    private static final int MAX_PAGE_SIZE = 100;

    private final RetrievalLogRepository retrievalLogRepository;
    private final PgChunkRepository pgChunkRepository;

    public RetrievalLogService(RetrievalLogRepository retrievalLogRepository,
                               PgChunkRepository pgChunkRepository) {
        this.retrievalLogRepository = retrievalLogRepository;
        this.pgChunkRepository = pgChunkRepository;
    }

    public PageResponse<RetrievalLogSummary> list(int page, int size, String mode, String kbId, String keyword) {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        RetrievalMode modeFilter = null;
        if (mode != null && !mode.trim().isEmpty()) {
            try {
                modeFilter = RetrievalMode.valueOf(mode.trim());
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Invalid mode: " + mode);
            }
        }
        String kbFilter = blankToNull(kbId);
        String keywordFilter = blankToNull(keyword);
        return retrievalLogRepository.findPage(page, size, modeFilter, kbFilter, keywordFilter);
    }

    public RetrievalLogDetail detail(String rawId) {
        long id;
        try {
            id = Long.parseLong(rawId);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("id must be a number");
        }
        RetrievalLogDetail detail = retrievalLogRepository.findDetailById(id)
                .orElseThrow(() -> new NotFoundException("Retrieval log not found: " + id));
        List<RetrievalLogItemResponse> items = detail.getItems();
        if (!items.isEmpty()) {
            List<String> parentIds = items.stream()
                    .map(RetrievalLogItemResponse::getParentId)
                    .distinct()
                    .toList();
            Map<String, ParentChunkContent> contents = pgChunkRepository.findParentContentsByIds(parentIds);
            for (RetrievalLogItemResponse item : items) {
                ParentChunkContent chunk = contents.get(item.getParentId());
                if (chunk != null) {
                    item.setParentIndex(chunk.getParentIndex());
                    item.setContent(chunk.getContent());
                }
            }
        }
        return detail;
    }

    private String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
