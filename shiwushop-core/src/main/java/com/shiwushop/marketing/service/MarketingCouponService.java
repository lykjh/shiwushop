package com.shiwushop.marketing.service;

import com.shiwushop.marketing.dto.*;
import com.shiwushop.marketing.vo.*;

import java.util.List;

/** 处理领券、兑换、平台补偿发券及优惠券到期。 */
public interface MarketingCouponService {
    /** 同用户、活动及请求键复用原发放义务，重试不重复消耗领取额度。 */
    CouponGrantVO claim(Long user, Long activity, String key);

    /** 兑换码扣次、创建发放义务及预算预占同事务，后续失败不能吞掉兑换次数。 */
    CouponGrantVO redeem(Long user, String key, CouponRedemption request);

    /** 补偿重试核对完整请求摘要，禁止用同一幂等键更换收券人或凭据。 */
    CouponGrantVO compensate(Long actor, Long activity, String key, CompensationGrant request);

    /** 由管理员按请求键为指定券活动批量生成兑换码。 */
    List<CouponCodeVO> createCodes(Long actor, Long activity, String key, CouponCodeBatch request);

    /** 由管理员停用指定兑换码，已停用时返回现有记录。 */
    CouponCodeVO disableCode(Long actor, Long id, ActivityReason reason);

    /** 由管理员分页查询指定券活动的兑换码。 */
    CouponCodeVO.Page codes(Long actor, Long activity, Long afterId, int size, String status);

    /** 按状态和店铺查询买家本人的优惠券。 */
    CouponVO.Page coupons(Long user, Long afterId, int size, String status, Long shop);

    /** 按来源和游标查询买家本人的领券记录。 */
    CouponGrantVO.Page grants(Long user, Long afterId, int size, String kind);

    /** 列出已到期、需要处理的优惠券 ID。 */
    List<Long> expiredCoupons();

    /** RESERVED 券由订单收尾；已用券只释放剩余承诺，保留 USED 状态供退款追溯。 */
    void expire(Long id);
}
