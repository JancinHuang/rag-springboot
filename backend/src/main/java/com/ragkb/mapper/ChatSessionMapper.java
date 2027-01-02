package com.ragkb.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.dto.ConversationResponse;
import com.ragkb.entity.ChatSessionEntity;

/**
 * MyBatis-Plus mapper for the MySQL chat_session table. Insert/count/delete use BaseMapper in
 * ChatSessionRepository; ownership-scoped scalar reads, the ordered page query and the explicit
 * updated_at touch keep hand-written SQL so their exact WHERE / ORDER BY / LIMIT / timestamp
 * semantics stay identical to the previous JdbcTemplate implementation.
 */
public interface ChatSessionMapper extends BaseMapper<ChatSessionEntity> {

    @Select("SELECT kb_id FROM chat_session WHERE id = #{id} AND user_id = #{userId}")
    String selectKbIdByIdAndUserId(@Param("id") String id, @Param("userId") String userId);

    @Select("SELECT title FROM chat_session WHERE id = #{id} AND user_id = #{userId}")
    String selectTitleByIdAndUserId(@Param("id") String id, @Param("userId") String userId);

    @Update("UPDATE chat_session SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    int touch(@Param("id") String id);

    @Select("SELECT id, kb_id, title, created_at, updated_at FROM chat_session "
            + "WHERE user_id = #{userId} ORDER BY updated_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}")
    List<ConversationResponse> selectByUserIdPage(@Param("userId") String userId,
                                                  @Param("limit") int limit,
                                                  @Param("offset") int offset);
}
