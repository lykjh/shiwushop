package com.shiwushop.user.mapper.user;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.user.entity.user.UserAccount;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 持久化登录账号状态、密码哈希和会话鉴权版本。 */
public interface UserAccountMapper extends BaseMapper<UserAccount> {
    /** 仅在账号启用且原版本匹配时写入新密码哈希并更新鉴权版本。 */
    @Update("""
            UPDATE user_accounts SET password_hash=#{hash}, password_changed_at=NOW(), auth_version=auth_version+1
            WHERE user_id=#{userId} AND auth_version=#{version} AND status='ACTIVE'
            """)
    int changePassword(@Param("userId") Long userId, @Param("version") int version,
                       @Param("hash") String hash);

    /** 换绑手机号后撤销旧会话，与密码变更使用同一鉴权版本。 */
    @Update("UPDATE user_accounts SET auth_version=auth_version+1 WHERE user_id=#{userId} " +
            "AND auth_version=#{version} AND status='ACTIVE'")
    int bumpAuthVersion(@Param("userId") Long userId, @Param("version") int version);

    /** 按用户 ID 锁定并读取登录账号字段。 */
    @Select("""
            SELECT user_id, username, password_hash, role, status, auth_version
            FROM user_accounts WHERE user_id = #{userId} FOR UPDATE
            """)
    UserAccount lockById(@Param("userId") Long userId);

    /** 仅在原状态和原鉴权版本匹配时更新账号状态并递增版本。 */
    @Update("UPDATE user_accounts SET status=#{status},auth_version=auth_version+1 " +
            "WHERE user_id=#{userId} AND auth_version=#{version} AND status=#{oldStatus}")
    int changeStatus(@Param("userId") Long userId, @Param("version") int version,
                     @Param("oldStatus") String oldStatus, @Param("status") String status);
}
