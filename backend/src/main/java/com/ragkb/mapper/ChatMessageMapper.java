package com.ragkb.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.entity.ChatMessageEntity;

/**
 * MyBatis-Plus mapper for the MySQL chat_message table. Insert/update/delete and ordered
 * single-table lists use BaseMapper + LambdaQueryWrapper in ChatMessageRepository; the
 * ownership JOIN for feedback and the "latest N then oldest-first" history query stay as
 * annotated SQL so their exact semantics are preserved.
 */
public interface ChatMessageMapper extends BaseMapper<ChatMessageEntity> {

    /**
     * Returns the row id and feedback column for a message owned by userId (join chat_session).
     * Empty list = message not found or belongs to another user; one row with null feedback =
     * message exists with no feedback yet (mapped to a one-element list containing null by the
     * repository). The non-null id is selected on purpose: a single nullable column would make
     * MyBatis skip the row entirely when feedback is NULL.
     */
    @Select("SELECT m.id, m.feedback FROM chat_message m "
            + "JOIN chat_session s ON s.id = m.session_id "
            + "WHERE m.id = #{messageId} AND s.user_id = #{userId}")
    List<ChatMessageEntity> selectFeedbackRowsForUser(@Param("messageId") String messageId,
                                                      @Param("userId") String userId);

    /** Latest N messages of a session, returned oldest-first for LLM history injection. */
    @Select("SELECT role, content FROM ("
            + "SELECT role, content, created_at, id FROM chat_message "
            + "WHERE session_id = #{sessionId} ORDER BY created_at DESC, id DESC LIMIT #{limit}"
            + ") t ORDER BY created_at ASC, id ASC")
    List<ChatMessageEntity> selectRecentMessages(@Param("sessionId") String sessionId,
                                                 @Param("limit") int limit);
}
