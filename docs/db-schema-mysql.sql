-- ============================================================================
-- MySQL 8.0 schema for database `rag_meta` (MYSQL_DB).
--
-- Split copy of SECTION 1 of docs/db-schema.sql, mounted into
-- /docker-entrypoint-initdb.d by docker-compose.yml. The mysql image creates
-- MYSQL_DATABASE (rag_meta) and executes this file on first start with an empty
-- data volume. Keep this file in sync with docs/db-schema.sql (authoritative).
-- ============================================================================

-- ============================================================================
-- SECTION 1: MySQL 8.0 — database `rag_meta` (MYSQL_DB)
-- ============================================================================

CREATE TABLE IF NOT EXISTS knowledge_base (
    id            CHAR(36)     NOT NULL,
    name          VARCHAR(128) NOT NULL,
    description   VARCHAR(1024)         DEFAULT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_kb_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS document (
    id            CHAR(36)     NOT NULL,
    kb_id         CHAR(36)     NOT NULL,
    filename      VARCHAR(255) NOT NULL,
    mime_type     VARCHAR(128) NOT NULL,
    size_bytes    BIGINT       NOT NULL DEFAULT 0,
    storage_path  VARCHAR(512) NOT NULL,
    status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING', -- PENDING|PARSING|CHUNKING|EMBEDDING|READY|FAILED
    error_message VARCHAR(1024)         DEFAULT NULL,
    chunk_count   INT          NOT NULL DEFAULT 0,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_document_kb (kb_id, created_at),
    CONSTRAINT fk_document_kb FOREIGN KEY (kb_id) REFERENCES knowledge_base (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Application users for JWT authentication. `user` is backticked because USER is a
-- MySQL built-in function name. Passwords are BCrypt hashes; token_version is reserved
-- for future "invalidate all tokens" support and is not checked in slice 1.
CREATE TABLE IF NOT EXISTS `user` (
    id             CHAR(36)     NOT NULL,
    username       VARCHAR(64)  NOT NULL,
    password_hash  VARCHAR(100) NOT NULL,
    role           VARCHAR(16)  NOT NULL DEFAULT 'USER',   -- USER|ADMIN
    enabled        TINYINT(1)   NOT NULL DEFAULT 1,
    token_version  INT          NOT NULL DEFAULT 0,        -- reserved; not checked in slice 1
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- user_id is the conversation owner; NULL for legacy rows created before auth existed.
-- Legacy NULL sessions are hidden from every user (including ADMIN).
CREATE TABLE IF NOT EXISTS chat_session (
    id            CHAR(36)     NOT NULL,
    kb_id         CHAR(36)     NOT NULL,
    user_id       CHAR(36)              DEFAULT NULL,
    title         VARCHAR(255)          DEFAULT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_session_kb (kb_id, updated_at),
    KEY idx_session_user (user_id, updated_at),
    CONSTRAINT fk_session_kb FOREIGN KEY (kb_id) REFERENCES knowledge_base (id) ON DELETE CASCADE,
    CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES `user` (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS chat_message (
    id            CHAR(36)     NOT NULL,
    session_id    CHAR(36)     NOT NULL,
    role          VARCHAR(16)  NOT NULL,                 -- user|assistant
    content       MEDIUMTEXT   NOT NULL,
    mode          VARCHAR(32)           DEFAULT NULL,    -- VECTOR|BM25|HYBRID_RRF|HYBRID_RRF_RERANK
    feedback      VARCHAR(8)            DEFAULT NULL,    -- UP|DOWN (answer feedback, nullable)
    suggested_questions TEXT            DEFAULT NULL,    -- JSON string array (assistant follow-up questions)
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_message_session (session_id, created_at),
    CONSTRAINT fk_message_session FOREIGN KEY (session_id) REFERENCES chat_session (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Citations attached to an assistant message. parent_id / chunk_index match the
-- identifiers stored in PostgreSQL (rag_kb.parent_chunk / child_chunk).
CREATE TABLE IF NOT EXISTS message_citation (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    message_id    CHAR(36)     NOT NULL,
    parent_id     CHAR(36)     NOT NULL,
    chunk_index   INT          NOT NULL,
    doc_id        CHAR(36)     NOT NULL,
    rank_no       INT          NOT NULL,
    score         DOUBLE       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_citation_message (message_id, rank_no),
    CONSTRAINT fk_citation_message FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Configurable example questions shown on the chat welcome screen for a knowledge base.
CREATE TABLE IF NOT EXISTS sample_question (
    id            CHAR(36)     NOT NULL,
    kb_id         CHAR(36)     NOT NULL,
    question      VARCHAR(500) NOT NULL,
    sort_order    INT          NOT NULL DEFAULT 0,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_sample_question_kb (kb_id, sort_order, created_at),
    CONSTRAINT fk_sample_question_kb FOREIGN KEY (kb_id) REFERENCES knowledge_base (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Audit trail for business mutations (knowledge base/document/conversation/sample question/feedback).
CREATE TABLE IF NOT EXISTS audit_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    biz_type      VARCHAR(32)  NOT NULL,                 -- KNOWLEDGE_BASE|DOCUMENT|CONVERSATION|SAMPLE_QUESTION|MESSAGE_FEEDBACK|USER
    biz_id        VARCHAR(64)  NOT NULL,
    biz_name      VARCHAR(255)          DEFAULT NULL,
    operation     VARCHAR(16)  NOT NULL,                 -- CREATE|UPDATE|DELETE|FEEDBACK
    operator      VARCHAR(64)  NOT NULL DEFAULT 'admin',
    before_json   MEDIUMTEXT            DEFAULT NULL,
    after_json    MEDIUMTEXT            DEFAULT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_audit_created (created_at),
    KEY idx_audit_biz (biz_type, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Per-request telemetry, one row per retrieval/answer call.
CREATE TABLE IF NOT EXISTS retrieval_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    kb_id         CHAR(36)     NOT NULL,
    message_id    CHAR(36)              DEFAULT NULL,
    mode          VARCHAR(32)  NOT NULL,
    query_text    TEXT         NOT NULL,
    recall_ms     INT          NOT NULL DEFAULT 0,
    rerank_ms     INT          NOT NULL DEFAULT 0,
    ttft_ms       INT          NOT NULL DEFAULT 0,
    total_ms      INT          NOT NULL DEFAULT 0,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_retrieval_log_kb (kb_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Per-result citation detail for a retrieval log entry: mirrors the citations
-- returned by /api/v1/retrieval/search and /api/v1/chat/stream (parent_id + chunk_index).
CREATE TABLE IF NOT EXISTS retrieval_log_item (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    log_id        BIGINT       NOT NULL,
    parent_id     CHAR(36)     NOT NULL,
    chunk_index   INT          NOT NULL,
    doc_id        CHAR(36)     NOT NULL,
    rank_no       INT          NOT NULL,
    score         DOUBLE       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_retrieval_log_item_log (log_id, rank_no),
    CONSTRAINT fk_retrieval_log_item_log FOREIGN KEY (log_id) REFERENCES retrieval_log (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
