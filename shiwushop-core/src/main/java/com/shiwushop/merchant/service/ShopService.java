package com.shiwushop.merchant.service;

import com.shiwushop.merchant.dto.shop.ShopCreateDTO;
import com.shiwushop.merchant.dto.shop.ShopProfileUpdateDTO;
import com.shiwushop.merchant.vo.shop.ShopDetailVO;
import com.shiwushop.merchant.vo.shop.ShopPageVO;
import com.shiwushop.merchant.vo.shop.ShopVO;

import java.util.List;
import java.util.Collection;

import com.shiwushop.merchant.entity.shop.Shop;

/** 处理店铺的公开读取、管理及归属变更。 */
public interface ShopService {
    /** 跨模块只读店铺快照；写入与归属锁使用本模块的命令接口。 */
    Shop findById(Long shopId);

    /** 在调用方事务中锁定店铺，用于协调归属变更。 */
    Shop lockById(Long shopId);

    /** 在同一个事务中按主键顺序锁定购物车涉及的店铺。 */
    List<Shop> lockByIds(Collection<Long> ids);

    /** 秒杀事务共享读取店铺归属，允许并行读取并阻止交易期间转店或停业。 */
    Shop shareById(Long shopId);

    /** 按店铺 ID 集合批量读取店铺记录。 */
    List<Shop> findByIds(Collection<Long> shopIds);

    /** 管理员创建店铺并指定初始店主，返回管理视图。 */
    ShopVO create(ShopCreateDTO dto, Long adminId);

    /** 转移店铺归属，使旧店主失去后续写入权限。 */
    ShopVO changeOwner(Long shopId, Long newOwnerId);

    /** 启用或停用店铺，并更新其公开可见状态。 */
    ShopVO changeStatus(Long shopId, Integer enabled);

    /** 返回管理员可见的全部店铺资料。 */
    List<ShopVO> adminList();

    /** 按分类和页码查询启用中的公开店铺。 */
    ShopPageVO publicList(Long categoryId, int page, int size);

    /** 按 ID 查询店铺详情和公开分类；当前实现只检查店铺是否存在。 */
    ShopDetailVO publicDetail(Long id);

    /** 列出当前用户作为店主的店铺。 */
    List<ShopVO> listMine(Long userId);

    /** 店主更新自己店铺的展示资料。 */
    ShopVO updateProfile(Long shopId, Long userId, ShopProfileUpdateDTO dto);
}
