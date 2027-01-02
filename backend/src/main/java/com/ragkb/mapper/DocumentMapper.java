package com.ragkb.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.dto.DocumentRecord;

/**
 * MyBatis-Plus mapper for the MySQL document table.
 *
 * Simple CRUD/count/exists/non-terminal list use BaseMapper + LambdaQueryWrapper in
 * DocumentRepository. The conditional status-machine UPDATEs and the ordered/filtered reads
 * keep hand-written SQL annotations so their exact WHERE / ORDER BY / LIMIT semantics and
 * matched-row counts stay identical to the previous JdbcTemplate implementation.
 */
public interface DocumentMapper extends BaseMapper<DocumentRecord> {

    @Select("SELECT id, kb_id, filename, mime_type, size_bytes, storage_path, status, error_message, "
            + "chunk_count, created_at, updated_at FROM document WHERE kb_id = #{kbId} "
            + "ORDER BY created_at DESC LIMIT #{limit} OFFSET #{offset}")
    List<DocumentRecord> selectByKbIdPage(@Param("kbId") String kbId,
                                          @Param("limit") int limit,
                                          @Param("offset") int offset);

    @Select("SELECT storage_path FROM document WHERE kb_id = #{kbId} AND storage_path IS NOT NULL")
    List<String> selectStoragePathsByKbId(@Param("kbId") String kbId);

    @Update("UPDATE document SET status = #{newStatus}, error_message = NULL "
            + "WHERE id = #{id} AND status = #{expectedStatus}")
    int transitionStatus(@Param("id") String id,
                         @Param("expectedStatus") String expectedStatus,
                         @Param("newStatus") String newStatus);

    @Update("UPDATE document SET status = #{newStatus}, chunk_count = #{chunkCount}, error_message = NULL "
            + "WHERE id = #{id} AND status = #{expectedStatus}")
    int transitionStatusWithChunkCount(@Param("id") String id,
                                       @Param("expectedStatus") String expectedStatus,
                                       @Param("newStatus") String newStatus,
                                       @Param("chunkCount") long chunkCount);

    @Update("UPDATE document SET status = 'FAILED', error_message = #{errorMessage}, chunk_count = 0 "
            + "WHERE id = #{id}")
    int markFailed(@Param("id") String id, @Param("errorMessage") String errorMessage);
}
