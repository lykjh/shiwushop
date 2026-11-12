package com.shiwushop.merchant.dto.staff;

import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

/**
 * @param roles 当前账号可使用的角色集合
 */
public record ShopStaffGrantDTO(
    /** 店铺员工的授权角色列表。 */
    @NotEmpty Set<String> roles
) {
}
