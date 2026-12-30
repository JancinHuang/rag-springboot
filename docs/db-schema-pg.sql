-- ============================================================================
-- PostgreSQL 17 + pgvector schema for database `rag_kb` (DB_NAME).
--
-- Split copy of SECTION 2 of docs/db-schema.sql, mounted into
-- /docker-entrypoint-initdb.d by docker-compose.yml. The pgvector image creates
-- POSTGRES_DB (rag_kb) and executes this file on first start with an empty data
-- volume (CREATE EXTENSION vector requires the pgvector image). Keep this file
-- in sync with docs/db-schema.sql (authoritative).
-- ============================================================================

-- ============================================================================
-- SECTION 2: PostgreSQL 17 + pgvector — database `rag_kb` (DB_NAME)
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS vector;

-- Parent chunk: the larger context window handed to the LLM / returned in citations.
CREATE TABLE IF NOT EXISTS parent_chunk (
    id            CHAR(36)     PRIMARY KEY,
    kb_id         CHAR(36)     NOT NULL,
    doc_id        CHAR(36)     NOT NULL,
    parent_index  INT          NOT NULL,
    content       TEXT         NOT NULL,
    char_start    INT                   DEFAULT NULL,
    char_end      INT                   DEFAULT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (doc_id, parent_index)
);

-- Child chunk: the small unit that is embedded and matched (with sliding-window overlap).
CREATE TABLE IF NOT EXISTS child_chunk (
    id            CHAR(36)     PRIMARY KEY,
    parent_id     CHAR(36)     NOT NULL REFERENCES parent_chunk (id) ON DELETE CASCADE,
    kb_id         CHAR(36)     NOT NULL,
    doc_id        CHAR(36)     NOT NULL,
    chunk_index   INT          NOT NULL,          -- ordinal within parent, starts at 0
    content       TEXT         NOT NULL,
    char_start    INT                   DEFAULT NULL,
    char_end      INT                   DEFAULT NULL,
    embedding     vector(1024),                   -- see dimension note at top of file
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (parent_id, chunk_index)
);

CREATE INDEX IF NOT EXISTS idx_parent_chunk_doc ON parent_chunk (doc_id);
CREATE INDEX IF NOT EXISTS idx_child_chunk_doc ON child_chunk (doc_id);
CREATE INDEX IF NOT EXISTS idx_child_chunk_parent ON child_chunk (parent_id);
-- HNSW index for cosine similarity; requires a fixed vector dimension (1024 above).
CREATE INDEX IF NOT EXISTS idx_child_chunk_embedding
    ON child_chunk USING hnsw (embedding vector_cosine_ops);
