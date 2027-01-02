package com.ragkb.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ragkb.dto.SampleQuestionResponse;
import com.ragkb.entity.SampleQuestionEntity;
import com.ragkb.mapper.SampleQuestionMapper;

/**
 * MySQL rag_meta access for sample_question (chat welcome-screen example questions per KB).
 *
 * Migrated to MyBatis-Plus: insert/update/delete use BaseMapper + LambdaUpdateWrapper; the
 * list/detail JOINs with kb_name and their ordering stay as annotated SQL on SampleQuestionMapper.
 */
@Repository
public class SampleQuestionRepository {

    private final SampleQuestionMapper sampleQuestionMapper;

    public SampleQuestionRepository(SampleQuestionMapper sampleQuestionMapper) {
        this.sampleQuestionMapper = sampleQuestionMapper;
    }

    public List<SampleQuestionResponse> findAll() {
        return sampleQuestionMapper.selectAllWithKbName();
    }

    public List<SampleQuestionResponse> findByKbId(String kbId) {
        return sampleQuestionMapper.selectByKbIdWithKbName(kbId);
    }

    public Optional<SampleQuestionResponse> findById(String id) {
        return Optional.ofNullable(sampleQuestionMapper.selectByIdWithKbName(id));
    }

    public int insert(String id, String kbId, String question, int sortOrder) {
        SampleQuestionEntity entity = new SampleQuestionEntity();
        entity.setId(id);
        entity.setKbId(kbId);
        entity.setQuestion(question);
        entity.setSortOrder(sortOrder);
        return sampleQuestionMapper.insert(entity);
    }

    public int update(String id, String kbId, String question, int sortOrder) {
        return sampleQuestionMapper.update(null, new LambdaUpdateWrapper<SampleQuestionEntity>()
                .set(SampleQuestionEntity::getKbId, kbId)
                .set(SampleQuestionEntity::getQuestion, question)
                .set(SampleQuestionEntity::getSortOrder, sortOrder)
                .eq(SampleQuestionEntity::getId, id));
    }

    public int deleteById(String id) {
        return sampleQuestionMapper.deleteById(id);
    }
}
