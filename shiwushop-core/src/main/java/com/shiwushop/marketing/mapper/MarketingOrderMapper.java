package com.shiwushop.marketing.mapper;

import com.shiwushop.marketing.service.MarketingPricingService.Allocation;
import com.shiwushop.marketing.model.MarketingBudgetHold;
import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 保存订单优惠快照、用券占用、活动限额及退款冲回。 */
public interface MarketingOrderMapper {
    /** 冻结订单项的优惠金额、承担方分摊和规则快照。 */
    @Insert("""
            INSERT INTO order_promotion_allocations(order_item_id,activity_id,benefit_kind,user_coupon_id,tier_id,
              amount,platform_amount,merchant_amount,platform_share_bp,rule_snapshot)
            VALUES(#{item},#{a.activityId},#{a.kind},#{a.userCouponId},#{a.tierId},#{a.amount},
              #{a.platformAmount},#{a.amount}-#{a.platformAmount},#{a.platformShareBp},
              JSON_SET(#{a.ruleSnapshot},'$.reservationVersion',#{version}))
            """)
    void snapshot(@Param("item") long item, @Param("a") Allocation allocation, @Param("version") Long version);

    /** 为订单预占属于该用户的有效可用券。 */
    @Update("""
            UPDATE user_coupons SET status='RESERVED',reserved_order_id=#{order},reserved_until=#{until},
              reservation_version=reservation_version+1
            WHERE id=#{id} AND user_id=#{user} AND status='AVAILABLE' AND expires_at>#{now}
            """)
    int reserveCoupon(@Param("id") long id, @Param("user") long user, @Param("order") long order,
                      @Param("until") LocalDateTime until, @Param("now") LocalDateTime now);

    /** 加锁读取用户券当前的预占版本。 */
    @Select("SELECT reservation_version FROM user_coupons WHERE id=#{id} FOR UPDATE")
    long couponVersion(long id);

    /** 从父预算预占划转金额，余额不足时更新零行。 */
    @Update("""
            UPDATE marketing_budget_holds SET held_amount=held_amount-#{amount},status='PARTIAL'
            WHERE id=#{id} AND held_amount>=#{amount}
            """)
    int transfer(@Param("id") long id, @Param("amount") BigDecimal amount);

    /** 在预算额度内更新预占和已支出金额。 */
    @Update("""
            UPDATE marketing_budgets SET held_amount=held_amount+#{held},spent_amount=spent_amount+#{spent},version=version+1
            WHERE id=#{id} AND held_amount+spent_amount+#{held}+#{spent}<=budget_amount
            """)
    int changeBudget(@Param("id") long id, @Param("held") BigDecimal held, @Param("spent") BigDecimal spent);

    /** 写入订单或售后导致的预算流水。 */
    @Insert("""
            INSERT INTO marketing_budget_entries(budget_id,hold_id,operation_key,event_kind,held_delta,spent_delta,
              held_after,spent_after,budget_after,order_id,after_sale_case_id,created_at)
            SELECT id,#{hold},#{key},#{kind},#{held},#{spent},held_amount,spent_amount,budget_amount,#{order},#{sale},#{now}
            FROM marketing_budgets WHERE id=#{budget}
            """)
    void entry(@Param("budget") long budget, @Param("hold") long hold, @Param("key") String key,
               @Param("kind") String kind,
               @Param("held") BigDecimal held, @Param("spent") BigDecimal spent, @Param("order") long order,
               @Param("sale") Long sale, @Param("now") LocalDateTime now);

    /** 按预算和 ID 顺序锁定订单的全部预算占用。 */
    @Select("""
            SELECT h.* FROM marketing_budget_holds h WHERE h.source_kind='ORDER' AND h.source_id=#{order}
            ORDER BY h.budget_id,h.id FOR UPDATE
            """)
    List<MarketingBudgetHold> holds(long order);

    /** 结束预算预占并登记实际支出与释放金额。 */
    @Update("""
            UPDATE marketing_budget_holds SET held_amount=0,spent_amount=#{spent},released_amount=released_amount+#{released},
              status=#{state} WHERE id=#{id}
            """)
    void finishHold(@Param("id") long id, @Param("spent") BigDecimal spent, @Param("released") BigDecimal released,
                    @Param("state") String state);

    /** 将退回的订单预占金额恢复到父预算占用。 */
    @Update("UPDATE marketing_budget_holds SET held_amount=held_amount+#{amount},status='HELD' WHERE id=#{id}")
    void restoreParent(@Param("id") long id, @Param("amount") BigDecimal amount);

    /**
     * @param id 优惠券 ID
     * @param version 记录当前的并发控制版本
     */
    record CouponUse(long id, long version) {
    }

    /** 从优惠快照读取订单用券 ID 和预占版本。 */
    @Select("""
            SELECT DISTINCT a.user_coupon_id id,CAST(a.rule_snapshot->>'$.reservationVersion' AS UNSIGNED) version
            FROM order_promotion_allocations a JOIN order_items i ON i.id=a.order_item_id
            WHERE i.order_id=#{order} AND a.user_coupon_id IS NOT NULL
            """)
    CouponUse couponUse(long order);

    /** 只在订单和预占版本匹配时结束用券占用。 */
    @Update("""
            UPDATE user_coupons SET status=#{state},reserved_order_id=NULL,reserved_until=NULL,used_order_id=#{used}
            WHERE id=#{use.id} AND reserved_order_id=#{order} AND reservation_version=#{use.version} AND status='RESERVED'
            """)
    int finishCoupon(@Param("use") CouponUse use, @Param("order") long order, @Param("state") String state,
                     @Param("used") Long used);

    /**
     * @param id 营销活动 ID
     * @param code 营销活动编号
     * @param perUserLimit 每个用户允许使用或购买的次数、数量上限
     * @param quantity 当前订单项、发货项或商品操作的件数
     */
    record SaleScope(long id, String code, Integer perUserLimit, int quantity) {
    }

    /** 读取订单中使用会员价或限时优惠的活动 SKU 与购买件数。 */
    @Select("""
            SELECT s.id,a.activity_code code,s.per_user_limit,i.quantity FROM order_items i
            JOIN order_promotion_allocations p ON p.order_item_id=i.id AND p.benefit_kind IN ('MEMBER','LIMITED')
            JOIN marketing_activity_skus s ON s.id=CAST(p.rule_snapshot->>'$.activitySkuId' AS UNSIGNED)
            JOIN marketing_activities a ON a.id=s.activity_id WHERE i.order_id=#{order} ORDER BY a.activity_code,s.id FOR UPDATE
            """)
    List<SaleScope> scopes(long order);

    /** 在活动销售上限内更新已占和已付款数量。 */
    @Update("""
            UPDATE marketing_activity_skus SET reserved_qty=reserved_qty+#{held},paid_qty=paid_qty+#{paid}
            WHERE id=#{id} AND (sales_limit IS NULL OR reserved_qty+paid_qty+#{held}+#{paid}<=sales_limit)
            """)
    int scopeDelta(@Param("id") long id, @Param("held") int held, @Param("paid") int paid);

    /** 为用户初始化活动购买额度。 */
    @Insert("""
            INSERT INTO marketing_user_quotas(activity_id,activity_code,user_id,quota_kind,period_key)
            SELECT activity_id,#{code},#{user},'BUY','ALL' FROM marketing_activity_skus WHERE id=#{scope}
            ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(marketing_user_quotas.id)
            """)
    void initializeBuy(@Param("scope") long scope, @Param("code") String code, @Param("user") long user);

    /** 按活动编码和用户调整购买额度的占用与消耗。 */
    @Update("""
            UPDATE marketing_user_quotas SET reserved_count=reserved_count+#{held},consumed_count=consumed_count+#{paid}
            WHERE activity_code=#{code} AND user_id=#{user} AND quota_kind='BUY' AND period_key='ALL'
              AND (#{held}<=0 OR reserved_count+consumed_count+#{held}<=#{cap})
            """)
    int quotaDelta(@Param("code") String code, @Param("user") long user, @Param("held") int held,
                   @Param("paid") int paid, @Param("cap") int cap);

    record OrderBudget(long id, long activityId, Long shopId) {}

    /** 按预算 ID 顺序加锁，退款可直接按承担方读取原订单分摊。 */
    @Select("""
            SELECT b.id,b.activity_id,b.shop_id FROM marketing_budgets b WHERE EXISTS
              (SELECT 1 FROM marketing_budget_holds h WHERE h.budget_id=b.id AND h.source_kind='ORDER' AND h.source_id=#{order})
            ORDER BY b.id FOR UPDATE
            """)
    List<OrderBudget> lockOrderBudgets(long order);

    /**
     * @param saleItem 售后单中的商品处理项
     * @param orderItem 该业务引用的订单明细
     * @param allocation 当前业务关联的分摊记录
     * @param activity 关联的营销活动
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param ranges 原订单项中被分配或退款的件数区间
     * @param platform 平台侧的分摊或计算结果
     * @param merchant 商家侧的信息或计算结果
     */
    record RefundShare(long saleItem, long orderItem, long allocation, long activity, int quantity, String ranges,
                       BigDecimal platform, BigDecimal merchant) {
    }

    /** 读取售后项的数量分配及原订单优惠承担快照。 */
    @Select("""
            SELECT ai.id saleItem,i.id orderItem,a.id allocation,a.activity_id activity,i.quantity,
              ai.unit_allocation ranges,a.platform_amount platform,a.merchant_amount merchant
            FROM after_sale_items ai JOIN order_items i ON ai.order_item_id=i.id
            JOIN order_promotion_allocations a ON a.order_item_id=i.id WHERE ai.case_id=#{sale} ORDER BY ai.id,a.id
            """)
    List<RefundShare> refundShares(long sale);

    /** 登记售后项现金退款及成长值、积分冲回的基础分摊。 */
    @Insert("""
            INSERT INTO marketing_refund_allocations(after_sale_item_id,benefit_key,operation_key,cash_refund_amount,
              growth_reversal_amount,point_reversal_units,status,applied_at)
            SELECT ai.id,'BASE',CONCAT('REFUND:',ai.id,':BASE'),ai.refund_amount,COALESCE(-g.delta_amount,0),
              COALESCE(-p.available_delta+p.debt_delta,0),'APPLIED',#{now}
            FROM after_sale_items ai LEFT JOIN member_growth_entries g ON g.operation_key=CONCAT('REFUND_GROWTH:',ai.case_id,':',ai.order_item_id)
            LEFT JOIN member_point_entries p ON p.operation_key=CONCAT('REFUND_POINTS:',ai.case_id,':',ai.order_item_id)
            WHERE ai.case_id=#{sale}
            """)
    void refundedBase(@Param("sale") long sale, @Param("now") LocalDateTime now);

    /** 登记售后项对指定优惠分摊的商家与平台冲回。 */
    @Insert("""
            INSERT INTO marketing_refund_allocations(after_sale_item_id,promotion_allocation_id,benefit_key,operation_key,
              platform_reversal_amount,merchant_reversal_amount,status,applied_at)
            VALUES(#{a.saleItem},#{a.allocation},CONCAT('PROMO:',#{a.allocation}),CONCAT('REFUND:',#{a.saleItem},':',#{a.allocation}),
              #{platform},#{merchant},'APPLIED',#{now})
            """)
    void refundedShare(@Param("a") RefundShare share, @Param("platform") BigDecimal platform,
                       @Param("merchant") BigDecimal merchant, @Param("now") LocalDateTime now);

    /** 减少预算已支出金额并记录已退款额。 */
    @Update("""
            UPDATE marketing_budget_holds SET spent_amount=spent_amount-#{amount},refunded_amount=refunded_amount+#{amount},
              status=IF(authorized_amount=refunded_amount,'RELEASED','PARTIAL') WHERE id=#{id} AND spent_amount>=#{amount}
            """)
    int refundHold(@Param("id") long id, @Param("amount") BigDecimal amount);

    /** 判断该订单所有普通销售项是否已经退完。 */
    @Select("""
            SELECT NOT EXISTS(SELECT 1 FROM order_items i WHERE i.order_id=#{order} AND i.item_kind='SALE' AND i.quantity>
              (SELECT COALESCE(SUM(ai.quantity),0) FROM after_sale_items ai JOIN after_sale_cases c ON c.id=ai.case_id
               WHERE ai.order_item_id=i.id AND c.status='REFUNDED'))
            """)
    boolean fullyReturned(long order);

    /** 按已用订单及预占版本匹配返还优惠券，并递增版本。 */
    @Update("""
            UPDATE user_coupons SET status=#{state},used_order_id=NULL,reservation_version=reservation_version+1
            WHERE id=#{use.id} AND status='USED' AND used_order_id=#{order} AND reservation_version=#{use.version}
            """)
    int returnCoupon(@Param("use") CouponUse use, @Param("order") long order, @Param("state") String state);
}
