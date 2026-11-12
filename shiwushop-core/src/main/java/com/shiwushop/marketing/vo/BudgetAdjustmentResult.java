package com.shiwushop.marketing.vo;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * @param budget 关联的活动预算
 * @param budgetEntryId 预算流水 ID
 */
public record BudgetAdjustmentResult(
    /** 调整后的预算信息。 */
    @JsonUnwrapped BudgetVO budget,
    /** 本次预算调整流水 ID。 */
    Long budgetEntryId
) {
}
