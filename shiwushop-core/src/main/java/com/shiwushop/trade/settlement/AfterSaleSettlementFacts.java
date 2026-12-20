package com.shiwushop.trade.settlement;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 结算读取售后终态与退款事实；售后侧提供只读适配。 */
public interface AfterSaleSettlementFacts {
    /**
     * @param id 人工结算 ID
     * @param status 人工结算当前的状态
     * @param requestedCash 售后申请请求退回的现金金额
     * @param successfulCash 已确认成功的现金款项金额
     * @param unresolvedAttempts 仍没有确定结果的交易尝试次数
     * @param itemCount 明细记录的条数
     */
    record Case(long id, String status, BigDecimal requestedCash, BigDecimal successfulCash,
                int unresolvedAttempts, int itemCount) {
    }

    /** 读取指定订单的售后状态、退款金额和成功退款事实。 */
    Map<Long, List<Case>> casesByOrder(List<Long> orderIds);
}
