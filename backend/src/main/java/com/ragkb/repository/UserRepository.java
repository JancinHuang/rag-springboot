package com.ragkb.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ragkb.dto.UserRecord;
import com.ragkb.mapper.UserMapper;

/**
 * MySQL rag_meta access for the `user` table (backticked in SQL: USER is a MySQL built-in).
 * Passwords are stored only as BCrypt hashes; token_version is reserved for future token
 * invalidation and is not updated/checked in slice 1.
 *
 * Migrated to MyBatis-Plus: simple CRUD/count/exists/filtered page use BaseMapper +
 * LambdaQueryWrapper; the FOR UPDATE locking read stays as annotated SQL on UserMapper.
 */
@Repository
public class UserRepository {

    private final UserMapper userMapper;

    public UserRepository(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    public Optional<UserRecord> findById(String id) {
        return Optional.ofNullable(userMapper.selectById(id));
    }

    public Optional<UserRecord> findByUsername(String username) {
        UserRecord row = userMapper.selectOne(
                new LambdaQueryWrapper<UserRecord>().eq(UserRecord::getUsername, username));
        return Optional.ofNullable(row);
    }

    public boolean existsByUsername(String username) {
        Long count = userMapper.selectCount(
                new LambdaQueryWrapper<UserRecord>().eq(UserRecord::getUsername, username));
        return count != null && count > 0;
    }

    public int insert(String id, String username, String passwordHash, String role, boolean enabled) {
        UserRecord row = new UserRecord();
        row.setId(id);
        row.setUsername(username);
        row.setPasswordHash(passwordHash);
        row.setRole(role);
        row.setEnabled(enabled);
        row.setTokenVersion(0);
        return userMapper.insert(row);
    }

    public int updateRoleAndEnabled(String id, String role, boolean enabled) {
        return userMapper.update(null, new LambdaUpdateWrapper<UserRecord>()
                .set(UserRecord::getRole, role)
                .set(UserRecord::isEnabled, enabled)
                .eq(UserRecord::getId, id));
    }

    public int updatePasswordHash(String id, String passwordHash) {
        return userMapper.update(null, new LambdaUpdateWrapper<UserRecord>()
                .set(UserRecord::getPasswordHash, passwordHash)
                .eq(UserRecord::getId, id));
    }

    public List<UserRecord> findPage(String keyword, String role, Boolean enabled, int limit, int offset) {
        LambdaQueryWrapper<UserRecord> wrapper = buildFilter(keyword, role, enabled)
                .orderByDesc(UserRecord::getCreatedAt)
                .orderByDesc(UserRecord::getId)
                // limit/offset are validated ints from the service layer; the raw fragment keeps
                // the existing LIMIT/OFFSET semantics without changing this method's signature.
                .last("LIMIT " + limit + " OFFSET " + offset);
        return userMapper.selectList(wrapper);
    }

    public long count(String keyword, String role, Boolean enabled) {
        Long count = userMapper.selectCount(buildFilter(keyword, role, enabled));
        return count == null ? 0 : count;
    }

    /**
     * Locks and returns the ids of all currently enabled ADMIN rows. Must be called inside a
     * MySQL transaction (AdminUserService) so the last-admin check and the update are atomic.
     */
    public List<String> findEnabledAdminIdsForUpdate() {
        return userMapper.selectEnabledAdminIdsForUpdate();
    }

    private LambdaQueryWrapper<UserRecord> buildFilter(String keyword, String role, Boolean enabled) {
        LambdaQueryWrapper<UserRecord> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            // LambdaQueryWrapper.like does not escape LIKE wildcards; keep the existing escaping
            // so '%' / '_' / '\' in a keyword are matched literally as before.
            wrapper.like(UserRecord::getUsername, escapeLike(keyword));
        }
        if (role != null) {
            wrapper.eq(UserRecord::getRole, role);
        }
        if (enabled != null) {
            wrapper.eq(UserRecord::isEnabled, enabled);
        }
        return wrapper;
    }

    private String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
