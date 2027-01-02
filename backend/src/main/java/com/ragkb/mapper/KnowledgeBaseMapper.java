package com.ragkb.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.dto.KnowledgeBaseResponse;
import com.ragkb.entity.KnowledgeBaseEntity;

/**
 * MyBatis-Plus mapper for the MySQL knowledge_base table. CRUD/count use BaseMapper +
 * LambdaQueryWrapper in KnowledgeBaseRepository; list/detail queries keep the hand-written
 * aggregate SELECT (document_count subquery + created_at ordering) and map directly to the
 * API response DTO.
 */
public interface KnowledgeBaseMapper extends BaseMapper<KnowledgeBaseEntity> {

    @Select("SELECT kb.id, kb.name, kb.description, kb.created_at, kb.updated_at, "
            + "(SELECT COUNT(*) FROM document d WHERE d.kb_id = kb.id) AS document_count "
            + "FROM knowledge_base kb ORDER BY kb.created_at DESC")
    List<KnowledgeBaseResponse> selectAllWithDocumentCount();

    @Select("SELECT kb.id, kb.name, kb.description, kb.created_at, kb.updated_at, "
            + "(SELECT COUNT(*) FROM document d WHERE d.kb_id = kb.id) AS document_count "
            + "FROM knowledge_base kb WHERE kb.id = #{id}")
    KnowledgeBaseResponse selectByIdWithDocumentCount(@Param("id") String id);
}
