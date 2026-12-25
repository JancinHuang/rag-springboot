package com.ragkb.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ragkb.common.ApiResponse;
import com.ragkb.dto.SystemSettingsResponse;
import com.ragkb.service.SystemSettingsService;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    private final SystemSettingsService systemSettingsService;

    public SystemController(SystemSettingsService systemSettingsService) {
        this.systemSettingsService = systemSettingsService;
    }

    @GetMapping("/settings")
    public ApiResponse<SystemSettingsResponse> settings() {
        return ApiResponse.ok(systemSettingsService.settings());
    }
}
