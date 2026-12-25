-- 001: add chat_message.feedback (answer feedback: UP / DOWN, nullable).
-- Apply once to an existing rag_meta database (MySQL 8.0 does not support
-- ADD COLUMN IF NOT EXISTS, so run this migration only on databases created
-- before the column was added to docs/db-schema.sql):
--
--   mysql -h <MYSQL_HOST> -P <MYSQL_PORT> -u <MYSQL_USER> -p <MYSQL_DB> \
--         < docs/migrations/001_add_chat_message_feedback.sql
--
-- Columns already in docs/db-schema.sql:
--   feedback VARCHAR(8) DEFAULT NULL  -- UP | DOWN

ALTER TABLE chat_message
    ADD COLUMN feedback VARCHAR(8) DEFAULT NULL AFTER mode;
