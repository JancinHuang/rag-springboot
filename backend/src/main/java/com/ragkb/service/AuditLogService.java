package com.ragkb.service;

import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.AuditLogResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.repository.AuditLogRepository;

/**
 * Best-effort business mutation audit trail. record() never throws so audit failures cannot
 * break the business operation. There is no auth module yet, so operator defaults to "admin".
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    private static final int MAX_PAGE_SIZE = 100;
    private static final String OPERATOR = "admin";

    private static final Set<String> BIZ_TYPES = Set.of(
            "KNOWLEDGE_BASE", "DOCUMENT", "CONVERSATION", "SAMPLE_QUESTION", "MESSAGE_FEEDBACK");
    private static final Set<String> OPERATIONS = Set.of("CREATE", "UPDATE", "DELETE", "FEEDBACK");

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    public AuditLogService(AuditLogRepository auditLogRepository, ObjectMapper objectMapper) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Records one mutation snapshot. before/after may be null; serialization or DB failures
     * are logged and swallowed.
     */
    public void record(String bizType, String bizId, String bizName, String operation,
                       Object before, Object after) {
        try {
            String beforeJson = toJson(before);
            String afterJson = toJson(after);
            auditLogRepository.insert(bizType, bizId, truncate(bizName, 255), operation, OPERATOR,
                    beforeJson, afterJson);
        } catch (Exception ex) {
            log.warn("Failed to write audit log: bizType={}, bizId={}, operation={}: {}",
                    bizType, bizId, operation, ex.getMessage());
        }
    }

    public PageResponse<AuditLogResponse> list(int page, int size, String bizType, String operation) {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String bizTypeFilter = normalizeFilter(bizType, BIZ_TYPES, "bizType");
        String operationFilter = normalizeFilter(operation, OPERATIONS, "operation");
        return auditLogRepository.findPage(page, size, bizTypeFilter, operationFilter);
    }

    private String normalizeFilter(String raw, Set<String> allowed, String name) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String value = raw.trim();
        if (!allowed.contains(value)) {
            throw new IllegalArgumentException("Invalid " + name + ": " + raw);
        }
        return value;
    }

    private String toJson(Object value) throws Exception {
        return value == null ? null : objectMapper.writeValueAsString(value);
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
