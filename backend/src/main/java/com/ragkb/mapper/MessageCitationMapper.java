package com.ragkb.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.entity.MessageCitationEntity;

/**
 * MyBatis-Plus mapper for the MySQL message_citation table. Insert and ordered lookups use
 * BaseMapper + LambdaQueryWrapper in ChatMessageRepository; no hand-written SQL is needed.
 */
public interface MessageCitationMapper extends BaseMapper<MessageCitationEntity> {
}
