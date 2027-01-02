package com.ragkb.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.entity.AuditLogEntity;

/**
 * MyBatis-Plus mapper for the MySQL audit_log table. CRUD, filtered count and pagination use
 * BaseMapper + LambdaQueryWrapper/Page; no hand-written SQL is needed for this table.
 */
public interface AuditLogMapper extends BaseMapper<AuditLogEntity> {
}
