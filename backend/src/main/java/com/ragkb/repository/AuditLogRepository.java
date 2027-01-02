package com.ragkb.repository;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.AuditLogResponse;
import com.ragkb.dto.PageResponse;
import com.ragkb.entity.AuditLogEntity;
import com.ragkb.mapper.AuditLogMapper;

/**
 * MySQL rag_meta access for audit_log (business mutation audit trail).
 *
 * Migrated to MyBatis-Plus: insert and the filtered paginated query use BaseMapper +
 * LambdaQueryWrapper + Page (count SQL and LIMIT are produced by PaginationInnerInterceptor,
 * DbType.MYSQL). JSON snapshots stay raw strings in the entity and are parsed here.
 */
@Repository
public class AuditLogRepository {

    private final AuditLogMapper auditLogMapper;
    private final ObjectMapper objectMapper;

    public AuditLogRepository(AuditLogMapper auditLogMapper, ObjectMapper objectMapper) {
        this.auditLogMapper = auditLogMapper;
        this.objectMapper = objectMapper;
    }

    public void insert(String bizType, String bizId, String bizName, String operation,
                       String operator, String beforeJson, String afterJson) {
        AuditLogEntity entity = new AuditLogEntity();
        entity.setBizType(bizType);
        entity.setBizId(bizId);
        entity.setBizName(bizName);
        entity.setOperation(operation);
        entity.setOperator(operator);
        entity.setBeforeJson(beforeJson);
        entity.setAfterJson(afterJson);
        auditLogMapper.insert(entity);
    }

    public PageResponse<AuditLogResponse> findPage(int page, int size, String bizType, String operation) {
        LambdaQueryWrapper<AuditLogEntity> wrapper = new LambdaQueryWrapper<>();
        if (bizType != null) {
            wrapper.eq(AuditLogEntity::getBizType, bizType);
        }
        if (operation != null) {
            wrapper.eq(AuditLogEntity::getOperation, operation);
        }
        wrapper.orderByDesc(AuditLogEntity::getCreatedAt).orderByDesc(AuditLogEntity::getId);

        Page<AuditLogEntity> result = auditLogMapper.selectPage(new Page<>(page, size), wrapper);
        List<AuditLogResponse> items = result.getRecords().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return new PageResponse<>(page, size, result.getTotal(), items);
    }

    private AuditLogResponse toResponse(AuditLogEntity entity) {
        AuditLogResponse row = new AuditLogResponse();
        row.setId(entity.getId());
        row.setBizType(entity.getBizType());
        row.setBizId(entity.getBizId());
        row.setBizName(entity.getBizName());
        row.setOperation(entity.getOperation());
        row.setOperator(entity.getOperator());
        row.setBefore(parseJson(entity.getBeforeJson()));
        row.setAfter(parseJson(entity.getAfterJson()));
        row.setCreatedAt(entity.getCreatedAt());
        return row;
    }

    private Object parseJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception ex) {
            return null;
        }
    }
}
