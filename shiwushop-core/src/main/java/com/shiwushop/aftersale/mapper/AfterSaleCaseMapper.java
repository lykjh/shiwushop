package com.shiwushop.aftersale.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.aftersale.entity.AfterSaleCase;
import com.shiwushop.aftersale.entity.status.AfterSaleStatus;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/** 查询并更新售后申请及其处理状态。 */
public interface AfterSaleCaseMapper extends BaseMapper<AfterSaleCase> {
    /** 判断订单是否还有未完成的售后。 */
    @org.apache.ibatis.annotations.Select("SELECT EXISTS(SELECT 1 FROM after_sale_cases WHERE order_id=#{order} AND status IN ('REQUESTED','WAITING_RETURN','WAITING_RECEIPT','REFUNDING'))")
    boolean hasOpen(long order);

    /** 按售后单 ID 加锁读取。 */
    @Select("SELECT * FROM after_sale_cases WHERE id=#{id} FOR UPDATE")
    AfterSaleCase selectForUpdate(@Param("id") Long id);

    /** 按订单和游标读取买家侧售后单。 */
    List<AfterSaleCase> selectBuyerPage(@Param("orderId") Long orderId, @Param("beforeId") Long beforeId,
                                        @Param("limit") int limit);

    /** 按店铺、状态和游标读取商家侧售后单。 */
    List<AfterSaleCase> selectMerchantPage(@Param("shopId") Long shopId, @Param("beforeId") Long beforeId,
                                           @Param("status") AfterSaleStatus status, @Param("limit") int limit);

    /** 按订单和申请请求键查询已登记的售后单。 */
    @Select("SELECT * FROM after_sale_cases WHERE order_id=#{orderId} AND request_key=#{requestKey}")
    AfterSaleCase selectByRequestKey(@Param("orderId") Long orderId, @Param("requestKey") String requestKey);

    @Select("SELECT id FROM after_sale_cases WHERE order_id=#{orderId} AND case_origin='GROUP_FAILED' "
            + "ORDER BY id DESC LIMIT 1 FOR UPDATE")
    Long failedGroupRefund(@Param("orderId") Long orderId);

    /** 登记审核人、审核结果及下一状态。 */
    int review(@Param("id") Long id, @Param("next") AfterSaleStatus next,
               @Param("reviewer") Long reviewer, @Param("reason") String reason,
               @Param("now") LocalDateTime now, @Param("finishedAt") LocalDateTime finishedAt);

    /** 仅当原状态匹配时推进到目标状态。 */
    @Update("UPDATE after_sale_cases SET status=#{next} WHERE id=#{id} AND status=#{expected}")
    int transition(@Param("id") Long id, @Param("expected") AfterSaleStatus expected,
                   @Param("next") AfterSaleStatus next);

    /** 仅当原状态匹配时关闭买家撤回的售后单并记完成时间。 */
    @Update("UPDATE after_sale_cases SET status='CLOSED', finished_at=#{now} WHERE id=#{id} AND status=#{expected}")
    int withdraw(@Param("id") Long id, @Param("expected") AfterSaleStatus expected, @Param("now") LocalDateTime now);

    /** 记录售后退款完成及完成时间。 */
    int markRefunded(@Param("id") Long id, @Param("now") LocalDateTime now);
}
