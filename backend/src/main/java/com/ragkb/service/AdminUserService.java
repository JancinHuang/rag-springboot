package com.ragkb.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.ragkb.common.ConflictException;
import com.ragkb.common.NotFoundException;
import com.ragkb.common.UnauthorizedException;
import com.ragkb.common.UserRole;
import com.ragkb.common.UserRules;
import com.ragkb.dto.AdminUserCreateRequest;
import com.ragkb.dto.AdminUserPasswordResetRequest;
import com.ragkb.dto.AdminUserResponse;
import com.ragkb.dto.AdminUserUpdateRequest;
import com.ragkb.dto.PageResponse;
import com.ragkb.dto.UserRecord;
import com.ragkb.repository.UserRepository;

/**
 * Admin user management (list / create / update role+enabled / reset password; no hard delete).
 *
 * Protection rules: an admin cannot disable their own account, and the last enabled ADMIN
 * cannot be disabled or demoted. The check and update run in one MySQL transaction with the
 * enabled-admin rows locked via SELECT ... FOR UPDATE.
 *
 * Every write records a USER audit entry (CREATE/UPDATE). Snapshots never include passwords,
 * password hashes or tokens.
 */
@Service
public class AdminUserService {

    private static final int MAX_PAGE_SIZE = 100;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate mysqlTransactionTemplate;
    private final AuditLogService auditLogService;

    public AdminUserService(UserRepository userRepository,
                            PasswordEncoder passwordEncoder,
                            @Qualifier("mysqlTransactionTemplate") TransactionTemplate mysqlTransactionTemplate,
                            AuditLogService auditLogService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.mysqlTransactionTemplate = mysqlTransactionTemplate;
        this.auditLogService = auditLogService;
    }

    public PageResponse<AdminUserResponse> list(int page, int size, String keyword, String role, Boolean enabled) {
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String keywordFilter = keyword == null ? null : keyword.trim();
        if (keywordFilter != null && keywordFilter.isEmpty()) {
            keywordFilter = null;
        }
        String roleFilter = null;
        if (role != null && !role.trim().isEmpty()) {
            roleFilter = UserRules.validateRole(role);
        }
        long total = userRepository.count(keywordFilter, roleFilter, enabled);
        int offset = (page - 1) * size;
        List<AdminUserResponse> items = userRepository
                .findPage(keywordFilter, roleFilter, enabled, size, offset)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return new PageResponse<>(page, size, total, items);
    }

    public AdminUserResponse create(AdminUserCreateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String username = UserRules.normalizeUsername(request.getUsername());
        String password = UserRules.validatePassword(request.getPassword());
        String role = UserRules.validateRole(request.getRole());
        if (userRepository.existsByUsername(username)) {
            throw new ConflictException("Username already exists: " + username);
        }
        String id = UUID.randomUUID().toString();
        String hash = passwordEncoder.encode(password);
        try {
            userRepository.insert(id, username, hash, role, true);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("Username already exists: " + username);
        }
        UserRecord created = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found: " + id));
        auditLogService.record("USER", id, username, "CREATE", null, snapshot(created));
        return toResponse(created);
    }

    public AdminUserResponse update(String actorId, String targetId, AdminUserUpdateRequest request) {
        if (actorId == null || actorId.isBlank()) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String requestedRole = request.getRole() == null ? null : UserRules.validateRole(request.getRole());
        Boolean requestedEnabled = request.getEnabled();
        AtomicReference<Map<String, Object>> beforeRef = new AtomicReference<>();

        mysqlTransactionTemplate.executeWithoutResult(status -> {
            UserRecord target = userRepository.findById(targetId)
                    .orElseThrow(() -> new NotFoundException("User not found: " + targetId));
            beforeRef.set(snapshot(target));

            String nextRole = requestedRole == null ? target.getRole() : requestedRole;
            boolean nextEnabled = requestedEnabled == null ? target.isEnabled() : requestedEnabled;

            if (actorId != null && actorId.equals(targetId) && !nextEnabled) {
                throw new ConflictException("You cannot disable your own account");
            }
            boolean currentlyEnabledAdmin = UserRole.ADMIN.name().equals(target.getRole()) && target.isEnabled();
            boolean remainsEnabledAdmin = UserRole.ADMIN.name().equals(nextRole) && nextEnabled;
            if (currentlyEnabledAdmin && !remainsEnabledAdmin) {
                List<String> enabledAdmins = userRepository.findEnabledAdminIdsForUpdate();
                if (enabledAdmins.size() <= 1) {
                    throw new ConflictException("Cannot disable or demote the last administrator");
                }
            }
            int updated = userRepository.updateRoleAndEnabled(targetId, nextRole, nextEnabled);
            if (updated == 0) {
                throw new NotFoundException("User not found: " + targetId);
            }
        });

        UserRecord updated = userRepository.findById(targetId)
                .orElseThrow(() -> new NotFoundException("User not found: " + targetId));
        auditLogService.record("USER", targetId, updated.getUsername(), "UPDATE",
                beforeRef.get(), snapshot(updated));
        return toResponse(updated);
    }

    public void resetPassword(String targetId, AdminUserPasswordResetRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String password = UserRules.validatePassword(request.getPassword());
        UserRecord target = userRepository.findById(targetId)
                .orElseThrow(() -> new NotFoundException("User not found: " + targetId));
        String hash = passwordEncoder.encode(password);
        int updated = userRepository.updatePasswordHash(targetId, hash);
        if (updated == 0) {
            throw new NotFoundException("User not found: " + targetId);
        }
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("id", target.getId());
        before.put("username", target.getUsername());
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", target.getId());
        after.put("username", target.getUsername());
        after.put("passwordReset", true);
        auditLogService.record("USER", targetId, target.getUsername(), "UPDATE", before, after);
    }

    private Map<String, Object> snapshot(UserRecord user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", user.getId());
        map.put("username", user.getUsername());
        map.put("role", user.getRole());
        map.put("enabled", user.isEnabled());
        return map;
    }

    private AdminUserResponse toResponse(UserRecord user) {
        AdminUserResponse response = new AdminUserResponse();
        response.setId(user.getId());
        response.setUsername(user.getUsername());
        response.setRole(user.getRole());
        response.setEnabled(user.isEnabled());
        response.setCreatedAt(user.getCreatedAt());
        return response;
    }
}
