package com.shiwushop.common.auth;

/** 公共设施只请求权限判断；账号表和状态缓存由用户模块维护。 */
public interface AccountSecurity {
    /** 从鉴权状态缓存确认账号仍启用；缓存缺失或账号停用时要求重新登录。 */
    void checkActive(Long userId);

    /** 确认当前用户是启用中的商家；否则拒绝商家专属操作。 */
    void requireMerchant(Long userId);

    /** 管理权限使用用户模块的账号状态，公共设施不读取用户表。 */
    void requireAdmin(Long userId);
}
