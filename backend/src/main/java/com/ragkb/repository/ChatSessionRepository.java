package com.ragkb.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.ragkb.dto.ConversationResponse;
import com.ragkb.entity.ChatSessionEntity;
import com.ragkb.mapper.ChatSessionMapper;

/**
 * MySQL rag_meta access for chat_session. Every read/ownership check is scoped by user_id;
 * legacy rows with user_id = NULL are intentionally invisible to all users (including ADMIN).
 *
 * Migrated to MyBatis-Plus: insert/count/delete use BaseMapper; ownership-scoped scalar reads,
 * the ordered LIMIT/OFFSET page query and the explicit CURRENT_TIMESTAMP(3) touch stay as
 * annotated SQL on ChatSessionMapper.
 */
@Repository
public class ChatSessionRepository {

    private final ChatSessionMapper chatSessionMapper;

    public ChatSessionRepository(ChatSessionMapper chatSessionMapper) {
        this.chatSessionMapper = chatSessionMapper;
    }

    public Optional<String> findKbIdByIdAndUserId(String id, String userId) {
        return Optional.ofNullable(chatSessionMapper.selectKbIdByIdAndUserId(id, userId));
    }

    public boolean existsByIdAndUserId(String id, String userId) {
        Long count = chatSessionMapper.selectCount(new LambdaQueryWrapper<ChatSessionEntity>()
                .eq(ChatSessionEntity::getId, id)
                .eq(ChatSessionEntity::getUserId, userId));
        return count != null && count > 0;
    }

    public Optional<String> findTitleByIdAndUserId(String id, String userId) {
        return Optional.ofNullable(chatSessionMapper.selectTitleByIdAndUserId(id, userId));
    }

    public int insert(String id, String kbId, String title, String userId) {
        ChatSessionEntity entity = new ChatSessionEntity();
        entity.setId(id);
        entity.setKbId(kbId);
        entity.setTitle(title);
        entity.setUserId(userId);
        return chatSessionMapper.insert(entity);
    }

    public int touch(String id) {
        return chatSessionMapper.touch(id);
    }

    public int updateTitle(String id, String title) {
        return chatSessionMapper.update(null, new LambdaUpdateWrapper<ChatSessionEntity>()
                .set(ChatSessionEntity::getTitle, title)
                .eq(ChatSessionEntity::getId, id));
    }

    public List<ConversationResponse> findAllByUserId(String userId, int limit, int offset) {
        return chatSessionMapper.selectByUserIdPage(userId, limit, offset);
    }

    public long countByUserId(String userId) {
        Long count = chatSessionMapper.selectCount(new LambdaQueryWrapper<ChatSessionEntity>()
                .eq(ChatSessionEntity::getUserId, userId));
        return count == null ? 0 : count;
    }

    public int deleteById(String id) {
        return chatSessionMapper.deleteById(id);
    }
}
