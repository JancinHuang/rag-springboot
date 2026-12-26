-- 003: add sample_question table (configurable chat welcome-screen example questions per KB).
-- Apply once to an existing rag_meta database:
--
--   mysql -h <MYSQL_HOST> -P <MYSQL_PORT> -u <MYSQL_USER> -p <MYSQL_DB> \
--         < docs/migrations/003_add_sample_question.sql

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
