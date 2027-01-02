package com.ragkb.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ragkb.dto.UserRecord;

/**
 * MyBatis-Plus mapper for the MySQL `user` table. Simple CRUD/count/exists queries use
 * BaseMapper + LambdaQueryWrapper in UserRepository; the FOR UPDATE locking read keeps
 * hand-written SQL to preserve its exact semantics inside the admin transaction.
 */
public interface UserMapper extends BaseMapper<UserRecord> {

    /**
     * Locks and returns the ids of all currently enabled ADMIN rows. Must be called inside a
     * MySQL transaction (AdminUserService) so the last-admin check and the update are atomic.
     */
    @Select("SELECT id FROM `user` WHERE role = 'ADMIN' AND enabled = 1 FOR UPDATE")
    List<String> selectEnabledAdminIdsForUpdate();
}
