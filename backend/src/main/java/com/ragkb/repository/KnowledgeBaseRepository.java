package com.ragkb.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ragkb.dto.KnowledgeBaseResponse;
import com.ragkb.entity.KnowledgeBaseEntity;
import com.ragkb.mapper.KnowledgeBaseMapper;

/**
 * MySQL rag_meta access for knowledge_base. documentCount is aggregated from the document table
 * in the same query (all statuses).
 *
 * Migrated to MyBatis-Plus: CRUD/count use BaseMapper + LambdaQueryWrapper; the aggregate
 * list/detail SELECTs stay as annotated SQL on KnowledgeBaseMapper.
 */
@Repository
public class KnowledgeBaseRepository {

    private final KnowledgeBaseMapper knowledgeBaseMapper;

    public KnowledgeBaseRepository(KnowledgeBaseMapper knowledgeBaseMapper) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
    }

    public List<KnowledgeBaseResponse> findAll() {
        return knowledgeBaseMapper.selectAllWithDocumentCount();
    }

    public Optional<KnowledgeBaseResponse> findById(String id) {
        return Optional.ofNullable(knowledgeBaseMapper.selectByIdWithDocumentCount(id));
    }

    public boolean existsById(String id) {
        Long count = knowledgeBaseMapper.selectCount(
                new LambdaQueryWrapper<KnowledgeBaseEntity>().eq(KnowledgeBaseEntity::getId, id));
        return count != null && count > 0;
    }

    public int insert(String id, String name, String description) {
        KnowledgeBaseEntity entity = new KnowledgeBaseEntity();
        entity.setId(id);
        entity.setName(name);
        entity.setDescription(description);
        return knowledgeBaseMapper.insert(entity);
    }

    public int update(String id, String name, String description) {
        // Use an explicit update wrapper rather than updateById: description may legitimately be
        // null/empty and must be written to the column (updateById would skip null fields).
        return knowledgeBaseMapper.update(null, new LambdaUpdateWrapper<KnowledgeBaseEntity>()
                .set(KnowledgeBaseEntity::getName, name)
                .set(KnowledgeBaseEntity::getDescription, description)
                .eq(KnowledgeBaseEntity::getId, id));
    }

    public int deleteById(String id) {
        return knowledgeBaseMapper.deleteById(id);
    }
}
