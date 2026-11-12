package com.shiwushop.merchant.service;

import com.shiwushop.merchant.vo.shop.ReturnDestinationSnapshot;

import com.shiwushop.merchant.dto.shop.ShopReturnProfileSaveDTO;
import com.shiwushop.merchant.vo.shop.ReturnDestinationVO;
import com.shiwushop.merchant.vo.shop.ShopReturnProfileVO;

/** 维护店铺退货资料，并为售后流程提供冻结的收件信息。 */
public interface ShopReturnProfileService {
    /** 只读授权当前店主并返回其店铺的完整资料。 */
    ShopReturnProfileVO get(Long shopId, Long userId);

    /** 先锁店铺再锁配置，使整体覆盖与转店和退货快照串行。 */
    ShopReturnProfileVO save(Long shopId, Long userId, ShopReturnProfileSaveDTO dto);

    /** 在调用方事务锁定配置并复制密文，缺配置时阻止退货审核。 */
    ReturnDestinationSnapshot snapshotForReturn(Long shopId);

    /** 按快照原店铺和密钥版本解密，仅返回退货所需信息。 */
    ReturnDestinationVO decryptReturnDestination(ReturnDestinationSnapshot snapshot);
}
