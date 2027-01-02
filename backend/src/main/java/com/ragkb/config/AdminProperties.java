package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Initial administrator bootstrap settings (app.auth.admin.*). The username/password come
 * from ADMIN_USERNAME / ADMIN_PASSWORD; retry settings control startup DB readiness handling
 * (Docker first start) before failing fast.
 */
@ConfigurationProperties(prefix = "app.auth.admin")
public class AdminProperties {

    private String username = "admin";
    private String password = "";
    private int bootstrapRetryAttempts = 3;
    private long bootstrapRetryDelayMs = 5000;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username == null ? "" : username.trim();
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password == null ? "" : password;
    }

    public int getBootstrapRetryAttempts() {
        return bootstrapRetryAttempts;
    }

    public void setBootstrapRetryAttempts(int bootstrapRetryAttempts) {
        this.bootstrapRetryAttempts = Math.max(1, bootstrapRetryAttempts);
    }

    public long getBootstrapRetryDelayMs() {
        return bootstrapRetryDelayMs;
    }

    public void setBootstrapRetryDelayMs(long bootstrapRetryDelayMs) {
        this.bootstrapRetryDelayMs = Math.max(0, bootstrapRetryDelayMs);
    }
}
