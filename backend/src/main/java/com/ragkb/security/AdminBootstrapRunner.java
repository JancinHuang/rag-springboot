package com.ragkb.security;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.ragkb.common.UserRole;
import com.ragkb.common.UserRules;
import com.ragkb.config.AdminProperties;
import com.ragkb.repository.UserRepository;

/**
 * Creates the initial ADMIN account on startup from ADMIN_USERNAME / ADMIN_PASSWORD when
 * the username does not exist yet. The password is BCrypt hashed and never logged.
 *
 * - ADMIN_PASSWORD empty: skip with a warning (application still starts).
 * - Invalid username or weak password: fail startup.
 * - Database unavailable: retry bootstrap-retry-attempts times (delay
 *   bootstrap-retry-delay-ms), then fail startup so Docker's restart policy retries once
 *   MySQL is ready (compose also waits for the mysql healthcheck).
 * - Username already exists: leave the existing account untouched.
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AdminProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(AdminProperties properties,
                                UserRepository userRepository,
                                PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        String rawPassword = properties.getPassword();
        if (rawPassword == null || rawPassword.isBlank()) {
            log.warn("Admin bootstrap skipped: ADMIN_PASSWORD is empty; no initial admin was created");
            return;
        }
        String username = UserRules.normalizeUsername(properties.getUsername());
        String password = UserRules.validatePassword(rawPassword);

        int attempts = Math.max(1, properties.getBootstrapRetryAttempts());
        RuntimeException lastFailure = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                if (userRepository.existsByUsername(username)) {
                    log.info("Admin bootstrap: user '{}' already exists; leaving it unchanged", username);
                    return;
                }
                String id = UUID.randomUUID().toString();
                String hash = passwordEncoder.encode(password);
                try {
                    userRepository.insert(id, username, hash, UserRole.ADMIN.name(), true);
                    log.info("Admin bootstrap: created initial ADMIN user '{}'", username);
                } catch (DuplicateKeyException ex) {
                    log.info("Admin bootstrap: user '{}' already exists; leaving it unchanged", username);
                }
                return;
            } catch (RuntimeException ex) {
                lastFailure = ex;
                log.warn("Admin bootstrap attempt {}/{} failed: {}", attempt, attempts, describe(ex));
                if (attempt < attempts) {
                    sleepBeforeRetry();
                }
            }
        }
        throw new IllegalStateException("Admin bootstrap failed after " + attempts
                + " attempt(s): " + describe(lastFailure), lastFailure);
    }

    private void sleepBeforeRetry() {
        long delayMs = properties.getBootstrapRetryDelayMs();
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Admin bootstrap interrupted", ex);
        }
    }

    private String describe(Throwable ex) {
        if (ex == null) {
            return "unknown error";
        }
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }
}
