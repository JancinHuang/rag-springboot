-- 002: add chat_message.suggested_questions (JSON string array of suggested follow-up questions).
-- Apply once to an existing rag_meta database (MySQL 8.0 does not support
-- ADD COLUMN IF NOT EXISTS):
--
--   mysql -h <MYSQL_HOST> -P <MYSQL_PORT> -u <MYSQL_USER> -p <MYSQL_DB> \
--         < docs/migrations/002_add_chat_message_suggested_questions.sql
--
-- Column already in docs/db-schema.sql:
--   suggested_questions TEXT DEFAULT NULL  -- JSON array, e.g. ["q1","q2","q3"]

ALTER TABLE chat_message
    ADD COLUMN suggested_questions TEXT DEFAULT NULL AFTER feedback;
