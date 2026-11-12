package com.shiwushop.merchant.vo.staff;

import java.util.Set;

/**
 * @param shopId 店铺 ID
 * @param userId 用户 ID
 * @param roles 当前账号可使用的角色集合
 * @param status 店铺员工授权当前的状态
 * @param version 记录当前的并发控制版本
 * @param grantedByUserId 发放权益或授予权限的用户 ID
 * @param revokedByUserId 撤销授权或资质的用户 ID
 */
public record ShopStaffVO(
    /** 所属店铺 ID。 */
    Long shopId,
    /** 所属用户 ID。 */
    Long userId,
    /** 店铺员工的授权角色列表。 */
    Set<String> roles,
    /** 员工授权状态：ACTIVE 有效、REVOKED 已撤销。 */
    String status,
    /** 并发更新版本号。 */
    Long version,
    /** 授予员工权限的用户 ID。 */
    Long grantedByUserId,
    /** 撤销员工权限的用户 ID。 */
    Long revokedByUserId
) {
}
