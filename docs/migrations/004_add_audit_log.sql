-- 004: add audit_log table (business mutation audit trail).
-- Apply once to an existing rag_meta database:
--
--   mysql -h <MYSQL_HOST> -P <MYSQL_PORT> -u <MYSQL_USER> -p <MYSQL_DB> \
--         < docs/migrations/004_add_audit_log.sql

CREATE TABLE IF NOT EXISTS audit_log (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    biz_type      VARCHAR(32)  NOT NULL,
    biz_id        VARCHAR(64)  NOT NULL,
    biz_name      VARCHAR(255)          DEFAULT NULL,
    operation     VARCHAR(16)  NOT NULL,
    operator      VARCHAR(64)  NOT NULL DEFAULT 'admin',
    before_json   MEDIUMTEXT            DEFAULT NULL,
    after_json    MEDIUMTEXT            DEFAULT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_audit_created (created_at),
    KEY idx_audit_biz (biz_type, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
