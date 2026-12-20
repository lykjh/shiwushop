package com.shiwushop.marketing.mapper;

import org.apache.ibatis.annotations.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 保存活动下单的参与记录、拼团席位、砍价关联和积分兑换事实。 */
public interface MarketingOrderSourceMapper {
    /**
     * @param activityId 营销活动 ID
     * @param activitySkuId 活动 SKU ID
     * @param shopId 店铺 ID
     * @param productId 商品 ID
     * @param skuId 商品 SKU ID
     * @param businessType 普通、秒杀、拼团、砍价或积分兑换等交易类型
     * @param status 营销活动当前的状态
     * @param scopeRole 活动 SKU 在活动范围内的用途
     * @param productStatus 商品当前的上架或停售状态
     * @param skuStatus SKU 当前的销售状态
     * @param startAt 活动或业务期间的开始时间
     * @param endAt 活动或业务期间的结束时间
     * @param activityPrice 活动适用的销售单价
     * @param pointCostUnits 兑换所需的积分最小单位数
     * @param teamSize 一个团成功所需的成员人数
     * @param participationSeconds 活动参与资格的持续时间，单位为秒
     * @param perUserLimit 每个用户允许使用或购买的次数、数量上限
     * @param salesLimit 活动 SKU 可销售的总件数上限
     */
    record Scope(Long activityId, Long activitySkuId, Long shopId, Long productId, Long skuId,
                 String businessType, String status, String scopeRole, String productStatus, String skuStatus,
                 LocalDateTime startAt, LocalDateTime endAt, BigDecimal activityPrice,
                 Long pointCostUnits, Integer teamSize, Integer participationSeconds,
                 Integer perUserLimit, Integer salesLimit) { }

    /** 读取活动 SKU、关联商品及可交易状态。 */
    @Select("""
            SELECT a.id activity_id,s.id activity_sku_id,p.shop_id,p.id product_id,k.id sku_id,
              a.activity_type business_type,a.status,s.scope_role,p.status product_status,k.status sku_status,
              a.start_at,a.end_at,s.activity_price,s.point_cost_units,s.team_size,s.participation_seconds,
              s.per_user_limit,s.sales_limit
            FROM marketing_activity_skus s JOIN marketing_activities a ON a.id=s.activity_id
            JOIN skus k ON k.id=s.sku_id JOIN products p ON p.id=k.product_id WHERE s.id=#{id}
            """)
    Scope scope(long id);

    /** 锁定并读取活动 SKU 及其下单所需状态。 */
    @Select("""
            SELECT a.id activity_id,s.id activity_sku_id,p.shop_id,p.id product_id,k.id sku_id,
              a.activity_type business_type,a.status,s.scope_role,p.status product_status,k.status sku_status,
              a.start_at,a.end_at,s.activity_price,s.point_cost_units,s.team_size,s.participation_seconds,
              s.per_user_limit,s.sales_limit
            FROM marketing_activity_skus s JOIN marketing_activities a ON a.id=s.activity_id
            JOIN skus k ON k.id=s.sku_id JOIN products p ON p.id=k.product_id WHERE s.id=#{id} FOR UPDATE
            """)
    Scope lockScope(long id);

    /** 秒杀只修改活动 SKU 计数，其余表以共享当前读核对状态，避免活动级买家互斥。 */
    @Select("""
            SELECT a.id activity_id,s.id activity_sku_id,p.shop_id,p.id product_id,k.id sku_id,
              a.activity_type business_type,a.status,s.scope_role,p.status product_status,k.status sku_status,
              a.start_at,a.end_at,s.activity_price,s.point_cost_units,s.team_size,s.participation_seconds,
              s.per_user_limit,s.sales_limit
            FROM marketing_activity_skus s JOIN marketing_activities a ON a.id=s.activity_id
            JOIN skus k ON k.id=s.sku_id JOIN products p ON p.id=k.product_id WHERE s.id=#{id}
            FOR UPDATE OF s FOR SHARE OF a,p,k
            """)
    Scope lockFlashScope(long id);

    /** 在参与记录外键取得共享锁前锁定本行，避免后续更新计数时升级死锁。 */
    @Select("SELECT id FROM marketing_activity_skus WHERE id=#{id} FOR UPDATE")
    Long lockFlashSku(long id);

    /**
     * @param id 活动参与记录 ID
     * @param activitySkuId 活动 SKU ID
     * @param userId 用户 ID
     * @param requestKey 区分本次操作并支持重试核对的幂等请求键
     * @param requestHash 用于识别同键请求内容的摘要
     * @param orderId 订单 ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param status 活动参与记录当前的状态
     * @param expiresAt 凭证、活动资格或记录的失效时间
     * @param groupId 拼团单 ID
     */
    record Participation(Long id, Long activitySkuId, Long userId, String requestKey, byte[] requestHash,
                         Long orderId, int quantity, String status, LocalDateTime expiresAt, Long groupId) { }

    /** 按用户和请求键查询既有活动参与。 */
    @Select("SELECT id,activity_sku_id,user_id,request_key,request_hash,order_id,quantity,status,expires_at,group_id " +
            "FROM marketing_participations WHERE user_id=#{user} AND request_key=#{key}")
    Participation byRequest(@Param("user") long user, @Param("key") String key);

    /** 按 ID 加锁查询活动参与。 */
    @Select("SELECT id,activity_sku_id,user_id,request_key,request_hash,order_id,quantity,status,expires_at,group_id " +
            "FROM marketing_participations WHERE id=#{id} FOR UPDATE")
    Participation lockParticipation(long id);

    /** 按 ID 查询活动参与。 */
    @Select("SELECT id,activity_sku_id,user_id,request_key,request_hash,order_id,quantity,status,expires_at,group_id " +
            "FROM marketing_participations WHERE id=#{id}")
    Participation participation(long id);

    /**
     * @param id 拼团单 ID
     * @param activitySkuId 活动 SKU ID
     * @param leaderUserId 发起拼团的团长用户 ID
     * @param requiredMembers 拼团成功所需的已付款人数
     * @param reservedMembers 拼团当前已预占但尚未结算的席位数
     * @param paidMembers 当前团单已付款的人数
     * @param status 拼团单当前的状态
     * @param openedAt 业务记录从待处理进入开放状态的时间
     * @param expiresAt 凭证、活动资格或记录的失效时间
     */
    record GroupRoot(Long id, Long activitySkuId, Long leaderUserId, int requiredMembers,
                     int reservedMembers, int paidMembers, String status, LocalDateTime openedAt,
                     LocalDateTime expiresAt) { }

    /** 按 ID 加锁读取拼团人数、状态和截止时间。 */
    @Select("SELECT id,activity_sku_id,leader_user_id,required_members,reserved_members,paid_members,status,opened_at,expires_at " +
            "FROM marketing_groups WHERE id=#{id} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    GroupRoot lockGroup(long id);

    /** 按 ID 读取拼团人数、状态和截止时间。 */
    @Select("SELECT id,activity_sku_id,leader_user_id,required_members,reserved_members,paid_members,status,opened_at,expires_at " +
            "FROM marketing_groups WHERE id=#{id}")
    GroupRoot group(long id);

    /** 按拼团和用户读取已存在的参与 ID。 */
    @Select("SELECT id FROM marketing_participations WHERE group_id=#{group} AND user_id=#{user}")
    Long groupMember(@Param("group") long group, @Param("user") long user);

    /** 创建处于组团中的拼团记录。 */
    @Insert("""
            INSERT INTO marketing_groups(activity_sku_id,leader_user_id,required_members,status,expires_at)
            VALUES(#{scope},#{leader},#{members},'FORMING',#{expires})
            """)
    void insertGroup(@Param("scope") long scope, @Param("leader") long leader,
                     @Param("members") int members, @Param("expires") LocalDateTime expires);

    /**
     * @param id 砍价单 ID
     * @param participationId 营销活动参与记录 ID
     * @param activitySkuId 活动 SKU ID
     * @param userId 用户 ID
     * @param status 砍价单当前的状态
     * @param currentAmount 砍价单当前价格，单位为元
     * @param purchaseExpiresAt 活动参与者允许完成下单的截止时间
     */
    record BargainRoot(Long id, Long participationId, Long activitySkuId, Long userId,
                       String status, BigDecimal currentAmount, LocalDateTime purchaseExpiresAt) { }

    /** 按 ID 加锁查询砍价单的下单状态。 */
    @Select("SELECT id,participation_id,activity_sku_id,user_id,status,current_amount,purchase_expires_at " +
            "FROM marketing_bargains WHERE id=#{id} FOR UPDATE")
    BargainRoot lockBargain(long id);

    /** 按参与记录查询关联的砍价单。 */
    @Select("SELECT id,participation_id,activity_sku_id,user_id,status,current_amount,purchase_expires_at " +
            "FROM marketing_bargains WHERE participation_id=#{participation}")
    BargainRoot bargainForParticipation(long participation);

    /** 读取当前数据库连接最近生成的自增 ID。 */
    @Select("SELECT LAST_INSERT_ID()")
    long lastId();

    /** 登记活动 SKU、购买件数及请求摘要对应的预留参与。 */
    @Insert("""
            INSERT INTO marketing_participations(activity_sku_id,user_id,request_key,request_hash,quantity,
              status,expires_at,group_id)
            VALUES(#{scope},#{user},#{key},#{hash},#{quantity},'RESERVED',#{expires},#{group})
            """)
    void insertParticipation(@Param("scope") long scope, @Param("user") long user,
                             @Param("key") String key, @Param("hash") byte[] hash,
                             @Param("quantity") int quantity, @Param("expires") LocalDateTime expires,
                             @Param("group") Long group);

    /**
     * @param participationId 营销活动参与记录 ID
     * @param groupId 拼团单 ID
     * @param bargainId 砍价单 ID
     */
    record Association(Long participationId, Long groupId, Long bargainId) { }

    /** 读取指定订单关联的参与、拼团和砍价记录。 */
    @Select("""
            SELECT x.id participation_id,x.group_id,b.id bargain_id FROM marketing_participations x
            LEFT JOIN marketing_bargains b ON b.participation_id=x.id WHERE x.order_id=#{order}
            """)
    Association association(long order);

    /** 核对指定订单是否属于该用户同一已完成结算请求。 */
    @Select("""
            SELECT c.id FROM checkout_request_orders link JOIN checkout_requests c ON c.id=link.checkout_request_id
            WHERE link.order_id=#{order} AND c.user_id=#{user} AND c.idempotency_key=#{key}
              AND c.status='COMPLETED'
            """)
    Long replayOrder(@Param("order") long order, @Param("user") long user, @Param("key") String key);

    /**
     * @param shopId 店铺 ID
     * @param userId 用户 ID
     * @param businessType 普通、秒杀、拼团、砍价或积分兑换等交易类型
     * @param totalAmount 当前订单或账单的金额合计，单位为元
     * @param itemCount 明细记录的条数
     * @param skuId 商品 SKU ID
     * @param quantity 当前订单项、发货项或商品操作的件数
     * @param unitPrice 单件商品的销售金额，单位为元
     * @param payableAmount 扣除适用优惠后应付的金额，单位为元
     * @param sourceActivityId 产生本订单项或优惠的来源活动 ID
     * @param itemId 明细记录 ID
     */
    record OrderFacts(Long shopId, Long userId, String businessType, BigDecimal totalAmount,
                      int itemCount, Long skuId, int quantity, BigDecimal unitPrice, BigDecimal payableAmount,
                      Long sourceActivityId, Long itemId) { }

    /** 读取待关联订单的金额、商品、数量及来源事实。 */
    @Select("""
            SELECT o.shop_id,o.user_id,o.business_type,o.total_amount,
              (SELECT COUNT(*) FROM order_items WHERE order_id=o.id) item_count,
              i.sku_id,i.quantity,i.unit_price,i.payable_amount,i.source_activity_id,i.id item_id
            FROM orders o JOIN order_items i ON i.order_id=o.id WHERE o.id=#{order} ORDER BY i.id LIMIT 1
            """)
    OrderFacts orderFacts(long order);

    /** 仅对仍有效、未绑订单且属于该用户的参与记录绑定订单。 */
    @Update("""
            UPDATE marketing_participations SET order_id=#{order},status='RESERVED'
            WHERE id=#{participation} AND user_id=#{user} AND order_id IS NULL
              AND status IN ('RESERVED','QUALIFIED') AND expires_at>#{now}
            """)
    int bind(@Param("participation") long participation, @Param("user") long user,
             @Param("order") long order, @Param("now") LocalDateTime now);

    /** 只给未记录来源的指定订单项绑定活动。 */
    @Update("UPDATE order_items SET source_activity_id=#{activity} WHERE id=#{item} " +
            "AND order_id=#{order} AND source_activity_id IS NULL")
    int bindItem(@Param("item") long item, @Param("order") long order, @Param("activity") long activity);

    /** 在组团未过期且仍有空位时预占一个席位。 */
    @Update("""
            UPDATE marketing_groups SET reserved_members=reserved_members+1,version=version+1
            WHERE id=#{id} AND status='FORMING' AND expires_at>#{now}
              AND reserved_members+paid_members<required_members
            """)
    int reserveGroupSeat(@Param("id") long id, @Param("now") LocalDateTime now);

    /** 结清拼团预占席位，付款时累计人数并按条件推进成团。 */
    @Update("""
            UPDATE marketing_groups SET reserved_members=reserved_members-1,
              paid_members=paid_members+#{paid},
              expires_at=IF(#{paid}=1 AND opened_at IS NULL,#{expires},expires_at),
              status=IF(#{paid}=1 AND paid_members=required_members,'SUCCEEDED',status),
              succeeded_at=IF(#{paid}=1 AND paid_members=required_members,#{now},succeeded_at),
              opened_at=IF(#{paid}=1 AND opened_at IS NULL,#{now},opened_at),version=version+1
            WHERE id=#{id} AND reserved_members>0
              AND ((status='FORMING' AND (#{paid}=0 OR expires_at>#{now}))
                OR (#{paid}=0 AND status='FAILED'))
            """)
    int finishGroupSeat(@Param("id") long id, @Param("paid") int paid,
                        @Param("now") LocalDateTime now, @Param("expires") LocalDateTime expires);

    /** 将达标且仍在购买期限内的砍价单标记为已下单。 */
    @Update("UPDATE marketing_bargains SET status='ORDERED',version=version+1 " +
            "WHERE id=#{id} AND status='QUALIFIED' AND purchase_expires_at>#{now}")
    int orderBargain(@Param("id") long id, @Param("now") LocalDateTime now);

    /** 关闭已下单的砍价单并归还其发起额度。 */
    @Update("""
            UPDATE marketing_bargains b
            JOIN marketing_activity_skus s ON s.id=b.activity_sku_id
            JOIN marketing_activities a ON a.id=s.activity_id
            JOIN marketing_user_quotas q ON q.activity_code=a.activity_code AND q.user_id=b.user_id
                AND q.quota_kind='OPEN_BARGAIN' AND q.period_key='ALL'
            SET b.status='CLOSED', b.version=b.version+1,
                q.reserved_count=q.reserved_count-1, q.version=q.version+1
            WHERE b.participation_id=#{participation} AND b.status='ORDERED' AND q.reserved_count>0
            """)
    int closeBargainAndReleaseQuota(long participation);

    /** 对仍处于预留状态且绑定该订单的参与记录写入处理结果。 */
    @Update("UPDATE marketing_participations SET status=#{state},paid_at=IF(#{state}='PAID',#{now},paid_at) " +
            "WHERE id=#{id} AND status='RESERVED' AND order_id=#{order}")
    int finishParticipation(@Param("id") long id, @Param("order") long order,
                            @Param("state") String state, @Param("now") LocalDateTime now);

    /** 将已付款或待退款的参与记录标记为已退款。 */
    @Update("UPDATE marketing_participations SET status='REFUNDED' " +
            "WHERE id=#{id} AND status IN ('PAID','REFUND_PENDING')")
    int refundedParticipation(long id);

    /** 汇总指定售后单对该订单申请退款的件数。 */
    @Select("""
            SELECT COALESCE(SUM(ai.quantity),0) FROM after_sale_items ai
            JOIN order_items i ON i.id=ai.order_item_id WHERE ai.case_id=#{sale} AND i.order_id=#{order}
            """)
    int refundQuantity(@Param("sale") long sale, @Param("order") long order);

    /** 汇总指定订单已完成退款的件数。 */
    @Select("""
            SELECT COALESCE(SUM(ai.quantity),0) FROM after_sale_items ai
            JOIN after_sale_cases c ON c.id=ai.case_id JOIN order_items i ON i.id=ai.order_item_id
            WHERE c.order_id=#{order} AND c.status='REFUNDED'
            """)
    int refundedQuantity(long order);

    /** 登记订单扣减积分的来源账本记录和兑换状态。 */
    @Insert("""
            INSERT INTO point_redemptions(order_id,participation_id,activity_sku_id,user_id,
              spent_point_units,source_entry_id,status,request_key)
            VALUES(#{order},#{participation},#{scope},#{user},#{units},#{entry},'CREATED',#{key})
            """)
    void insertRedemption(@Param("order") long order, @Param("participation") long participation,
                          @Param("scope") long scope, @Param("user") long user,
                          @Param("units") long units, @Param("entry") long entry,
                          @Param("key") String key);

    /** 仅在原状态匹配时推进指定订单的积分兑换状态。 */
    @Update("UPDATE point_redemptions SET status=#{state} WHERE order_id=#{order} AND status=#{previous}")
    int redemptionState(@Param("order") long order, @Param("previous") String previous,
                        @Param("state") String state);

    /** 累计返还积分，返还量达到原消耗量时标记为已返还。 */
    @Update("""
            UPDATE point_redemptions SET returned_point_units=returned_point_units+#{units},
              status=IF(returned_point_units=spent_point_units,'RETURNED','RETURNING')
            WHERE order_id=#{order} AND returned_point_units+#{units}<=spent_point_units
            """)
    int returnPoints(@Param("order") long order, @Param("units") long units);
}
