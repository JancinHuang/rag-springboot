package com.ragkb.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;

/**
 * Connectivity probe for the two local databases.
 */
@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private final JdbcTemplate mysqlJdbcTemplate;
    private final JdbcTemplate postgresJdbcTemplate;

    public HealthController(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate,
                            @Qualifier("postgresJdbcTemplate") JdbcTemplate postgresJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
        this.postgresJdbcTemplate = postgresJdbcTemplate;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        Map<String, Object> mysql = probe(mysqlJdbcTemplate);
        Map<String, Object> postgres = probe(postgresJdbcTemplate);

        boolean mysqlUp = "UP".equals(mysql.get("status"));
        boolean postgresUp = "UP".equals(postgres.get("status"));

        data.put("status", mysqlUp && postgresUp ? "UP" : "DEGRADED");
        data.put("mysql", mysql);
        data.put("postgres", postgres);
        return ApiResponse.ok(data);
    }

    private Map<String, Object> probe(JdbcTemplate jdbcTemplate) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            result.put("status", "UP");
        } catch (Exception ex) {
            result.put("status", "DOWN");
            result.put("error", ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
        }
        return result;
    }
}
