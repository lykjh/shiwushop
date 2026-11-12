package com.shiwushop.user.mapper.user;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/** 保存账号注销申请、撤回期限和处理状态。 */
public interface AccountDeletionRequestMapper {
    /**
     * @param id 账号注销申请 ID
     * @param userId 用户 ID
     * @param status 账号注销申请当前的状态
     * @param requestedAt 申请发起的时间
     * @param deadlineAt 当前业务要求完成的截止时间
     * @param withdrawnAt 用户主动撤回申请的时间
     */
    record Request(Long id, Long userId, String status, LocalDateTime requestedAt,
                   LocalDateTime deadlineAt, LocalDateTime withdrawnAt) {
    }

    /** 读取该用户最新的一条注销申请。 */
    @Select("SELECT id,user_id,status,requested_at,deadline_at,withdrawn_at " +
            "FROM account_deletion_requests WHERE user_id=#{userId} ORDER BY id DESC LIMIT 1")
    Request latest(@Param("userId") Long userId);

    /** 读取该用户仍在等待处理的注销申请。 */
    @Select("SELECT id,user_id,status,requested_at,deadline_at,withdrawn_at " +
            "FROM account_deletion_requests WHERE user_id=#{userId} AND status='PENDING' LIMIT 1")
    Request pending(@Param("userId") Long userId);

    /** 为用户登记带截止时间的待处理注销申请。 */
    @Insert("INSERT INTO account_deletion_requests(user_id,status,requested_at,deadline_at) " +
            "VALUES(#{userId},'PENDING',#{requestedAt},#{deadlineAt})")
    void request(@Param("userId") Long userId, @Param("requestedAt") LocalDateTime requestedAt,
                 @Param("deadlineAt") LocalDateTime deadlineAt);

    /** 仅在申请仍待处理时记录撤回状态和时间。 */
    @Update("UPDATE account_deletion_requests SET status='WITHDRAWN',withdrawn_at=#{now} " +
            "WHERE id=#{id} AND status='PENDING'")
    int withdraw(@Param("id") Long id, @Param("now") LocalDateTime now);
}
