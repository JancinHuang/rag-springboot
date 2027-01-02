package com.ragkb.dto;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * Row model / MyBatis-Plus entity for the MySQL `user` table. Never returned directly by
 * controllers (responses use AdminUserResponse / AuthResponse.UserInfo without passwordHash).
 * The table name is backticked because USER is a MySQL built-in function name; ids are UUIDs
 * assigned by the application (IdType.INPUT).
 */
@TableName("`user`")
public class UserRecord {

    @TableId(value = "id", type = IdType.INPUT)
    private String id;
    private String username;
    private String passwordHash;
    private String role;
    private boolean enabled;
    private int tokenVersion;
    private LocalDateTime createdAt;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public void setTokenVersion(int tokenVersion) {
        this.tokenVersion = tokenVersion;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
