-- 005: add user table and chat_session.user_id (JWT auth + per-user conversations).
-- Apply once to an existing rag_meta database (MySQL 8.0 does not support
-- ADD COLUMN IF NOT EXISTS):
--
--   mysql -h <MYSQL_HOST> -P <MYSQL_PORT> -u <MYSQL_USER> -p <MYSQL_DB> \
--         < docs/migrations/005_add_user_and_session_owner.sql
--
-- The initial ADMIN account is not inserted here: it is created at startup by
-- AdminBootstrapRunner from ADMIN_USERNAME / ADMIN_PASSWORD (BCrypt hashed).
-- Existing chat_session rows keep user_id = NULL and stay hidden from all users.

CREATE TABLE IF NOT EXISTS `user` (
    id             CHAR(36)     NOT NULL,
    username       VARCHAR(64)  NOT NULL,
    password_hash  VARCHAR(100) NOT NULL,
    role           VARCHAR(16)  NOT NULL DEFAULT 'USER',
    enabled        TINYINT(1)   NOT NULL DEFAULT 1,
    token_version  INT          NOT NULL DEFAULT 0,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE chat_session
    ADD COLUMN user_id CHAR(36) DEFAULT NULL AFTER kb_id,
    ADD KEY idx_session_user (user_id, updated_at),
    ADD CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE SET NULL;
