package com.shiwushop.user.mapper.user;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/** 记录管理员操作账号的审计与处理事项。 */
public interface AdminAccountActionMapper {
    /** 保存管理员对指定账号执行的动作及原因摘要。 */
    @Insert("""
            INSERT INTO audit_events(actor_user_id,action,target_type,target_id,summary,occurred_at)
            VALUES(#{actor},#{action},'USER_ACCOUNT',#{target},#{summary},#{now})
            """)
    void audit(@Param("actor") Long actor, @Param("action") String action,
               @Param("target") Long target, @Param("summary") String summary,
               @Param("now") LocalDateTime now);

    /** 读取当前数据库连接最近写入的审计 ID。 */
    @Select("SELECT LAST_INSERT_ID()")
    Long lastAuditId();

    /** 将账号处理事项关联到触发该事项的审计记录。 */
    @Insert("""
            INSERT INTO account_action_items(audit_event_id,actor_user_id,target_user_id,reason,created_at)
            VALUES(#{auditId},#{actor},#{target},#{reason},#{now})
            """)
    void actionItem(@Param("auditId") Long auditId, @Param("actor") Long actor,
                    @Param("target") Long target, @Param("reason") String reason,
                    @Param("now") LocalDateTime now);

    /** 将指定账号尚未关闭的处理事项标为已解决。 */
    @Update("UPDATE account_action_items SET status='RESOLVED' " +
            "WHERE target_user_id=#{target} AND status='OPEN'")
    void resolveOpen(@Param("target") Long target);
}
