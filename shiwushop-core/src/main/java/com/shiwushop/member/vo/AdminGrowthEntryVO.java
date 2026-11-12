package com.shiwushop.member.vo;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * @param entry 关联的账本或业务流水
 * @param sourceEntryId 当前变更引用的来源账本流水 ID
 * @param actorUserId 执行该操作的用户 ID
 * @param evidenceRef 人工核对所用的凭据引用
 */
public record AdminGrowthEntryVO(
    /** 会员账本流水详情。 */
    @JsonUnwrapped MemberGrowthEntryVO entry,
    /** 被冲回的原成长入账流水 ID。 */
    Long sourceEntryId,
    /** 本次操作人用户 ID。 */
    Long actorUserId,
    /** 操作凭据引用。 */
    String evidenceRef
) {
}
