package com.ragkb.repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.dto.AuditLogResponse;
import com.ragkb.dto.PageResponse;

/**
 * MySQL rag_meta access for audit_log (business mutation audit trail).
 */
@Repository
public class AuditLogRepository {

    private final JdbcTemplate mysqlJdbcTemplate;
    private final ObjectMapper objectMapper;

    public AuditLogRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate,
                              ObjectMapper objectMapper) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void insert(String bizType, String bizId, String bizName, String operation,
                       String operator, String beforeJson, String afterJson) {
        mysqlJdbcTemplate.update(
                "INSERT INTO audit_log (biz_type, biz_id, biz_name, operation, operator, before_json, after_json) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                bizType, bizId, bizName, operation, operator, beforeJson, afterJson);
    }

    public PageResponse<AuditLogResponse> findPage(int page, int size, String bizType, String operation) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (bizType != null) {
            where.append(" AND biz_type = ?");
            params.add(bizType);
        }
        if (operation != null) {
            where.append(" AND operation = ?");
            params.add(operation);
        }
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log" + where, Long.class, params.toArray());
        long total = count == null ? 0 : count;

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((page - 1) * size);
        List<AuditLogResponse> items = mysqlJdbcTemplate.query(
                "SELECT id, biz_type, biz_id, biz_name, operation, operator, before_json, after_json, created_at "
                        + "FROM audit_log" + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    AuditLogResponse row = new AuditLogResponse();
                    row.setId(rs.getLong("id"));
                    row.setBizType(rs.getString("biz_type"));
                    row.setBizId(rs.getString("biz_id"));
                    row.setBizName(rs.getString("biz_name"));
                    row.setOperation(rs.getString("operation"));
                    row.setOperator(rs.getString("operator"));
                    row.setBefore(parseJson(rs.getString("before_json")));
                    row.setAfter(parseJson(rs.getString("after_json")));
                    Timestamp created = rs.getTimestamp("created_at");
                    row.setCreatedAt(created == null ? null : created.toLocalDateTime());
                    return row;
                },
                pageParams.toArray());
        return new PageResponse<>(page, size, total, items);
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
