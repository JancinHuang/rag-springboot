package com.ragkb.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.dto.SampleQuestionResponse;
import com.ragkb.entity.SampleQuestionEntity;

/**
 * MyBatis-Plus mapper for the MySQL sample_question table. CRUD/count use BaseMapper +
 * LambdaQueryWrapper in SampleQuestionRepository; the list/detail JOINs (kb_name) and their
 * multi-column ordering stay as annotated SQL returning the API response DTO.
 */
public interface SampleQuestionMapper extends BaseMapper<SampleQuestionEntity> {

    @Select("SELECT s.id, s.kb_id, kb.name AS kb_name, s.question, s.sort_order, s.created_at, s.updated_at "
            + "FROM sample_question s LEFT JOIN knowledge_base kb ON kb.id = s.kb_id "
            + "ORDER BY kb.name ASC, s.sort_order ASC, s.created_at ASC, s.id ASC")
    List<SampleQuestionResponse> selectAllWithKbName();

    @Select("SELECT s.id, s.kb_id, kb.name AS kb_name, s.question, s.sort_order, s.created_at, s.updated_at "
            + "FROM sample_question s LEFT JOIN knowledge_base kb ON kb.id = s.kb_id "
            + "WHERE s.kb_id = #{kbId} ORDER BY s.sort_order ASC, s.created_at ASC, s.id ASC")
    List<SampleQuestionResponse> selectByKbIdWithKbName(@Param("kbId") String kbId);

    @Select("SELECT s.id, s.kb_id, kb.name AS kb_name, s.question, s.sort_order, s.created_at, s.updated_at "
            + "FROM sample_question s LEFT JOIN knowledge_base kb ON kb.id = s.kb_id WHERE s.id = #{id}")
    SampleQuestionResponse selectByIdWithKbName(@Param("id") String id);
}
