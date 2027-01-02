package com.ragkb.dto;

/** PUT /api/v1/admin/users/{id} request body; null fields keep the existing value. */
public class AdminUserUpdateRequest {

    private String role;
    private Boolean enabled;

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }
}
