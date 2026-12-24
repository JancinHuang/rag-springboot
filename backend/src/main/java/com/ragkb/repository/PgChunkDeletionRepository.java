package com.ragkb.repository;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQL rag_kb chunk cleanup. Deletes child_chunk first, then parent_chunk, inside one
 * PostgreSQL transaction (step 1 of architecture.md §3).
 */
@Repository
public class PgChunkDeletionRepository {

    private final JdbcTemplate postgresJdbcTemplate;
    private final TransactionTemplate postgresTransactionTemplate;

    public PgChunkDeletionRepository(
            @Qualifier("postgresJdbcTemplate") JdbcTemplate postgresJdbcTemplate,
            @Qualifier("postgresTransactionTemplate") TransactionTemplate postgresTransactionTemplate) {
        this.postgresJdbcTemplate = postgresJdbcTemplate;
        this.postgresTransactionTemplate = postgresTransactionTemplate;
    }

    public int deleteByKbId(String kbId) {
        Integer deleted = postgresTransactionTemplate.execute(status -> {
            int children = postgresJdbcTemplate.update(
                    "DELETE FROM child_chunk WHERE kb_id = ?", kbId);
            int parents = postgresJdbcTemplate.update(
                    "DELETE FROM parent_chunk WHERE kb_id = ?", kbId);
            return children + parents;
        });
        return deleted == null ? 0 : deleted;
    }

    public int deleteByDocId(String docId) {
        Integer deleted = postgresTransactionTemplate.execute(status -> {
            int children = postgresJdbcTemplate.update(
                    "DELETE FROM child_chunk WHERE doc_id = ?", docId);
            int parents = postgresJdbcTemplate.update(
                    "DELETE FROM parent_chunk WHERE doc_id = ?", docId);
            return children + parents;
        });
        return deleted == null ? 0 : deleted;
    }
}
