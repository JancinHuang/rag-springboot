package com.ragkb.dto;

/** PUT /api/v1/admin/users/{id}/password request body. */
public class AdminUserPasswordResetRequest {

    private String password;

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
