package com.shiwushop.trade.mapper.payment;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.trade.entity.payment.PaymentAttempt;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Insert;

import java.time.LocalDateTime;

/** 保存订单支付尝试、二维码租约和模拟付款审计。 */
public interface PaymentAttemptMapper extends BaseMapper<PaymentAttempt> {
    /** 为本地模拟付款写入订单审计记录。 */
    @Insert("INSERT INTO audit_events(actor_user_id,action,target_type,target_id,summary,occurred_at) "
            + "VALUES(#{userId},'LOCAL_PAYMENT_SIMULATED','ORDER',#{orderId},"
            + "CONCAT('本地模拟付款，无真实扣款；paymentAttemptId=',#{paymentId}),#{now})")
    void auditSimulation(@Param("userId") Long userId, @Param("orderId") Long orderId,
                         @Param("paymentId") Long paymentId, @Param("now") LocalDateTime now);
    /** 读取指定订单最新的支付尝试。 */
    @Select("SELECT * FROM payment_attempts WHERE order_id = #{orderId} ORDER BY id DESC LIMIT 1")
    PaymentAttempt selectLatest(@Param("orderId") Long orderId);

    /** 锁定并读取指定订单最新的支付尝试。 */
    @Select("SELECT * FROM payment_attempts WHERE order_id = #{orderId} ORDER BY id DESC LIMIT 1 FOR UPDATE")
    PaymentAttempt selectLatestForUpdate(@Param("orderId") Long orderId);

    /** 按提交给支付渠道的商户单号读取支付尝试。 */
    @Select("SELECT * FROM payment_attempts WHERE out_trade_no = #{outTradeNo}")
    PaymentAttempt selectByOutTradeNo(@Param("outTradeNo") String outTradeNo);

    /** 登记渠道交易号和支付成功时间。 */
    int markSuccess(@Param("id") Long id, @Param("tradeNo") String tradeNo,
                    @Param("paidAt") LocalDateTime paidAt);

    /** 将可关闭的支付尝试更新为已关闭。 */
    int markClosed(@Param("id") Long id);

    /** 仅在待支付、未生成二维码且认领有效时保存二维码和有效期。 */
    @Update("UPDATE payment_attempts SET qr_code = #{qrCode}, qr_expires_at = #{expiresAt}, "
            + "qr_claim_token = NULL, qr_claim_expires_at = NULL "
            + "WHERE id = #{id} AND status = 'PENDING' AND qr_code IS NULL AND qr_claim_token = #{token}")
    int storeQrCode(@Param("id") Long id, @Param("qrCode") String qrCode,
                    @Param("expiresAt") LocalDateTime expiresAt, @Param("token") String token);

    /** 为待支付且尚无二维码的尝试获取二维码生成租约。 */
    @Update("UPDATE payment_attempts SET qr_claim_token = #{token}, qr_claim_expires_at = #{expiresAt} "
            + "WHERE id = #{id} AND status = 'PENDING' AND qr_code IS NULL "
            + "AND (qr_claim_expires_at IS NULL OR qr_claim_expires_at <= #{now})")
    int claimQrCode(@Param("id") Long id, @Param("token") String token,
                    @Param("expiresAt") LocalDateTime expiresAt, @Param("now") LocalDateTime now);
}
