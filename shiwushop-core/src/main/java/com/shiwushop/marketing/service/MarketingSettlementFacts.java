package com.shiwushop.marketing.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 成交时冻结的营销承担和已执行冲回；不按现行活动规则重新报价。 */
public interface MarketingSettlementFacts {
    /**
     * @param cashDiscount 从现金应付金额中扣除的优惠，单位为元
     * @param cashPlatform 平台承担的现金优惠金额
     * @param cashMerchant 商家承担的现金优惠金额
     * @param costPlatform 平台承担的权益成本
     * @param costRows 参与核算的成本分摊记录数
     * @param giftCostRows 参与核算的赠品成本记录数
     * @param pointCostRows 参与核算的积分兑换成本记录数
     * @param invalidCostRows 成本核对中不符合约束的分摊记录数
     */
    record Totals(BigDecimal cashDiscount, BigDecimal cashPlatform, BigDecimal cashMerchant,
                  BigDecimal costPlatform, int costRows, int giftCostRows, int pointCostRows,
                  int invalidCostRows) {
    }

    /**
     * @param caseId 售后申请 ID
     * @param baseCash 分摊计算所用的基础现金金额，单位为元
     * @param cashPlatform 平台承担的现金优惠金额
     * @param costPlatform 平台承担的权益成本
     * @param baseRows 用于核对的基础分摊记录数
     * @param itemRows 参与本次核算的明细记录数
     * @param pendingRows 仍待核对或处理的记录数
     */
    record Reversal(long caseId, BigDecimal baseCash, BigDecimal cashPlatform,
                    BigDecimal costPlatform, int baseRows, int itemRows, int pendingRows) {
    }

    /**
     * @param totals 当前核算范围的合计值
     * @param reversals 本次核算涉及的冲回明细
     */
    record Snapshot(Totals totals, List<Reversal> reversals) {
    }

    /** 读取订单的优惠承担快照和已经冲回的金额，供结算核对。 */
    Map<Long, Snapshot> snapshots(List<Long> orderIds);
}
