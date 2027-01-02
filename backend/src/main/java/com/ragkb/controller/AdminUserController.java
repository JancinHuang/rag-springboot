package com.ragkb.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.AdminUserCreateRequest;
import com.ragkb.dto.AdminUserPasswordResetRequest;
import com.ragkb.dto.AdminUserResponse;
import com.ragkb.dto.AdminUserUpdateRequest;
import com.ragkb.dto.PageResponse;
import com.ragkb.security.AuthenticatedUser;
import com.ragkb.service.AdminUserService;

/** Admin user management endpoints (ADMIN role enforced by SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    public ApiResponse<PageResponse<AdminUserResponse>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean enabled) {
        return ApiResponse.ok(adminUserService.list(page, size, keyword, role, enabled));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AdminUserResponse>> create(@RequestBody AdminUserCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(adminUserService.create(request)));
    }

    @PutMapping("/{id}")
    public ApiResponse<AdminUserResponse> update(@PathVariable String id,
                                                 @RequestBody AdminUserUpdateRequest request,
                                                 @AuthenticationPrincipal AuthenticatedUser actor) {
        String actorId = actor == null ? null : actor.id();
        return ApiResponse.ok(adminUserService.update(actorId, id, request));
    }

    @PutMapping("/{id}/password")
    public ApiResponse<Void> resetPassword(@PathVariable String id,
                                           @RequestBody AdminUserPasswordResetRequest request) {
        adminUserService.resetPassword(id, request);
        return ApiResponse.ok(null);
    }
}
