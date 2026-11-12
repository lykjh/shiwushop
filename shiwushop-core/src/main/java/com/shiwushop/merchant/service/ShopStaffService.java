package com.shiwushop.merchant.service;

import com.shiwushop.merchant.vo.staff.ShopStaffVO;

import java.util.List;
import java.util.Set;

/** 由当前店主管理本店员工授权。 */
public interface ShopStaffService {
    /** 店主先锁店再更新授权，撤权和员工业务写入形成确定先后。 */
    ShopStaffVO grant(Long ownerId, Long shopId, Long userId, Set<String> roles);
    /** 已撤权重复请求幂等；实际撤权与授权检查共享店铺行锁。 */
    ShopStaffVO revoke(Long ownerId, Long shopId, Long userId);
    /** 由当前店主读取本店的员工授权记录。 */
    List<ShopStaffVO> list(Long ownerId, Long shopId);
}
