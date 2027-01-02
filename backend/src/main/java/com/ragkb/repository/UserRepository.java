package com.ragkb.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.ragkb.dto.UserRecord;

/**
 * MySQL rag_meta access for the `user` table (backticked in SQL: USER is a MySQL built-in).
 * Passwords are stored only as BCrypt hashes; token_version is reserved for future token
 * invalidation and is not updated/checked in slice 1.
 */
@Repository
public class UserRepository {

    private static final String SELECT_COLUMNS =
            "SELECT id, username, password_hash, role, enabled, token_version, created_at FROM `user`";

    private final JdbcTemplate mysqlJdbcTemplate;

    public UserRepository(@Qualifier("mysqlJdbcTemplate") JdbcTemplate mysqlJdbcTemplate) {
        this.mysqlJdbcTemplate = mysqlJdbcTemplate;
    }

    public Optional<UserRecord> findById(String id) {
        List<UserRecord> rows = mysqlJdbcTemplate.query(
                SELECT_COLUMNS + " WHERE id = ?", this::mapRow, id);
        return rows.stream().findFirst();
    }

    public Optional<UserRecord> findByUsername(String username) {
        List<UserRecord> rows = mysqlJdbcTemplate.query(
                SELECT_COLUMNS + " WHERE username = ?", this::mapRow, username);
        return rows.stream().findFirst();
    }

    public boolean existsByUsername(String username) {
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user` WHERE username = ?", Long.class, username);
        return count != null && count > 0;
    }

    public int insert(String id, String username, String passwordHash, String role, boolean enabled) {
        return mysqlJdbcTemplate.update(
                "INSERT INTO `user` (id, username, password_hash, role, enabled, token_version) "
                        + "VALUES (?, ?, ?, ?, ?, 0)",
                id, username, passwordHash, role, enabled);
    }

    public int updateRoleAndEnabled(String id, String role, boolean enabled) {
        return mysqlJdbcTemplate.update(
                "UPDATE `user` SET role = ?, enabled = ? WHERE id = ?", role, enabled, id);
    }

    public int updatePasswordHash(String id, String passwordHash) {
        return mysqlJdbcTemplate.update(
                "UPDATE `user` SET password_hash = ? WHERE id = ?", passwordHash, id);
    }

    public List<UserRecord> findPage(String keyword, String role, Boolean enabled, int limit, int offset) {
        List<Object> params = new ArrayList<>();
        String where = buildWhere(keyword, role, enabled, params);
        params.add(limit);
        params.add(offset);
        return mysqlJdbcTemplate.query(
                SELECT_COLUMNS + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                this::mapRow, params.toArray());
    }

    public long count(String keyword, String role, Boolean enabled) {
        List<Object> params = new ArrayList<>();
        String where = buildWhere(keyword, role, enabled, params);
        Long count = mysqlJdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM `user`" + where, Long.class, params.toArray());
        return count == null ? 0 : count;
    }

    /**
     * Locks and returns the ids of all currently enabled ADMIN rows. Must be called inside a
     * MySQL transaction (AdminUserService) so the last-admin check and the update are atomic.
     */
    public List<String> findEnabledAdminIdsForUpdate() {
        return mysqlJdbcTemplate.query(
                "SELECT id FROM `user` WHERE role = 'ADMIN' AND enabled = 1 FOR UPDATE",
                (rs, rowNum) -> rs.getString(1));
    }

    private String buildWhere(String keyword, String role, Boolean enabled, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (keyword != null && !keyword.isEmpty()) {
            where.append(" AND username LIKE ?");
            params.add("%" + escapeLike(keyword) + "%");
        }
        if (role != null) {
            where.append(" AND role = ?");
            params.add(role);
        }
        if (enabled != null) {
            where.append(" AND enabled = ?");
            params.add(enabled);
        }
        return where.toString();
    }

    private String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private UserRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        UserRecord row = new UserRecord();
        row.setId(rs.getString("id"));
        row.setUsername(rs.getString("username"));
        row.setPasswordHash(rs.getString("password_hash"));
        row.setRole(rs.getString("role"));
        row.setEnabled(rs.getBoolean("enabled"));
        row.setTokenVersion(rs.getInt("token_version"));
        Timestamp created = rs.getTimestamp("created_at");
        row.setCreatedAt(created == null ? null : created.toLocalDateTime());
        return row;
    }
}
