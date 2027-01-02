package com.ragkb.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ragkb.dto.DocumentRecord;
import com.ragkb.mapper.DocumentMapper;

/**
 * MySQL rag_meta access for document. Status transitions use conditional UPDATEs
 * (WHERE id = ? AND status = expected) so concurrent delete/recovery cannot overwrite state.
 *
 * Migrated to MyBatis-Plus: CRUD/count/non-terminal list use BaseMapper + LambdaQueryWrapper;
 * the conditional state-machine UPDATEs and the ordered/filtered reads stay as annotated SQL
 * on DocumentMapper (see there for the exact SQL).
 */
@Repository
public class DocumentRepository {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PARSING = "PARSING";
    public static final String STATUS_CHUNKING = "CHUNKING";
    public static final String STATUS_EMBEDDING = "EMBEDDING";
    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    private final DocumentMapper documentMapper;

    public DocumentRepository(DocumentMapper documentMapper) {
        this.documentMapper = documentMapper;
    }

    public int insert(String id, String kbId, String filename, String mimeType,
                      long sizeBytes, String storagePath) {
        DocumentRecord row = new DocumentRecord();
        row.setId(id);
        row.setKbId(kbId);
        row.setFilename(filename);
        row.setMimeType(mimeType);
        row.setSizeBytes(sizeBytes);
        row.setStoragePath(storagePath);
        row.setStatus(STATUS_PENDING);
        row.setChunkCount(0);
        return documentMapper.insert(row);
    }

    public Optional<DocumentRecord> findById(String id) {
        return Optional.ofNullable(documentMapper.selectById(id));
    }

    public List<DocumentRecord> findByKbId(String kbId, int limit, int offset) {
        return documentMapper.selectByKbIdPage(kbId, limit, offset);
    }

    public long countByKbId(String kbId) {
        Long count = documentMapper.selectCount(
                new LambdaQueryWrapper<DocumentRecord>().eq(DocumentRecord::getKbId, kbId));
        return count == null ? 0 : count;
    }

    /** Storage paths of all documents in a KB, collected before the KB row is deleted. */
    public List<String> findStoragePathsByKbId(String kbId) {
        return documentMapper.selectStoragePathsByKbId(kbId);
    }

    public List<DocumentRecord> findNonTerminal() {
        return documentMapper.selectList(new LambdaQueryWrapper<DocumentRecord>()
                .in(DocumentRecord::getStatus, STATUS_PENDING, STATUS_PARSING, STATUS_CHUNKING, STATUS_EMBEDDING));
    }

    public int transitionStatus(String id, String expectedStatus, String newStatus) {
        return documentMapper.transitionStatus(id, expectedStatus, newStatus);
    }

    public int transitionStatusWithChunkCount(String id, String expectedStatus, String newStatus, long chunkCount) {
        return documentMapper.transitionStatusWithChunkCount(id, expectedStatus, newStatus, chunkCount);
    }

    public int markFailed(String id, String errorMessage) {
        return documentMapper.markFailed(id, errorMessage);
    }

    public int deleteById(String id) {
        return documentMapper.deleteById(id);
    }
}
