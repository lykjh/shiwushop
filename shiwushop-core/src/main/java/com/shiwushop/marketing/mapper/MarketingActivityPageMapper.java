package com.shiwushop.marketing.mapper;

import com.shiwushop.marketing.dto.BudgetProposal;
import com.shiwushop.marketing.dto.TierDraft;
import com.shiwushop.marketing.model.ActivityCouponRule;
import com.shiwushop.marketing.model.ActivityScope;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.List;

/** 仅用于活动列表。四组一对多数据各读一次，避免联表产生笛卡尔积及锁住编辑中的草稿。 */
public interface MarketingActivityPageMapper {
    String IDS = "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>";

    @Select("""
            <script>
            SELECT s.*,p.shop_id,sp.price silver,gp.price gold,pp.price platinum
            FROM marketing_activity_skus s
            JOIN skus k ON k.id=s.sku_id JOIN products p ON p.id=k.product_id
            """ + MarketingActivityMapper.MEMBER_PRICES +
            " WHERE s.activity_id IN " + IDS + " ORDER BY s.activity_id,s.id</script>")
    List<ActivityScope> scopes(@Param("ids") List<Long> ids);

    record Budget(Long activityId, String party, Long shopId, BigDecimal budgetAmount, Integer platformShareBp,
                  Long agreedByUserId, Long ownerUserId) {
        public BudgetProposal proposal() {
            return new BudgetProposal(party, shopId, budgetAmount, platformShareBp);
        }

        public boolean agreed() {
            return !"MERCHANT".equals(party) || agreedByUserId != null && agreedByUserId.equals(ownerUserId);
        }
    }

    @Select("""
            <script>
            SELECT b.activity_id,b.party,b.shop_id,b.budget_amount,b.platform_share_bp,b.agreed_by_user_id,s.owner_user_id
            FROM marketing_budgets b LEFT JOIN shops s ON s.id=b.shop_id
            WHERE b.activity_id IN
            """ + IDS + " ORDER BY b.activity_id,b.id</script>")
    List<Budget> budgets(@Param("ids") List<Long> ids);

    record Tier(Long activityId, BigDecimal thresholdAmount, BigDecimal reductionAmount, Long giftSkuId,
                Integer giftQuantity) {
        public TierDraft draft() {
            return new TierDraft(thresholdAmount, reductionAmount, giftSkuId, giftQuantity);
        }
    }

    @Select("""
            <script>
            SELECT t.activity_id,t.threshold_amount,t.reduction_amount,s.sku_id gift_sku_id,t.gift_quantity
            FROM marketing_threshold_tiers t LEFT JOIN marketing_activity_skus s ON s.id=t.gift_activity_sku_id
            WHERE t.activity_id IN
            """ + IDS + " ORDER BY t.activity_id,t.id</script>")
    List<Tier> tiers(@Param("ids") List<Long> ids);

    @Select("""
            <script>
            SELECT activity_id,face_amount,threshold_amount,issue_limit,per_user_limit,claim_end_at,validity_days,
                   fixed_expire_at,grant_mode,member_level_code
            FROM marketing_coupon_rules WHERE activity_id IN
            """ + IDS + "</script>")
    List<ActivityCouponRule> coupons(@Param("ids") List<Long> ids);
}
