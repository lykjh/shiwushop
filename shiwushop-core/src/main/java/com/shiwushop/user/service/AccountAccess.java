package com.shiwushop.user.service;

import com.shiwushop.common.auth.AccountSecurity;
import com.shiwushop.user.entity.user.UserAccount;

/** 账号状态、角色检查和经营者资格；调用方不接触账号 Mapper。 */
public interface AccountAccess extends AccountSecurity {
    /** 从数据库读取启用中的完整账号，供需要角色或鉴权版本的业务使用。 */
    UserAccount requireActive(Long userId);

    /** 开店和转店共用经营者资格检查；保持与店铺操作相同的事务。 */
    UserAccount requireShopOwner(Long userId, String missingMessage);

    /** 店铺写入成功后提升普通用户；用户角色的写入只留在用户模块。 */
    void promoteMerchant(Long userId);
}
