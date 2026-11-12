package com.shiwushop.merchant.mapper.staff;

import com.shiwushop.merchant.entity.staff.ShopStaffGrant;
import org.apache.ibatis.annotations.*;

import java.util.List;

/** 保存店员的商品、库存与履约操作授权。 */
public interface ShopStaffGrantMapper {
    /** 按店铺和用户加锁读取员工授权。 */
    @Select("SELECT * FROM shop_staff_grants WHERE shop_id = #{shopId} AND user_id = #{userId} FOR UPDATE")
    ShopStaffGrant selectForUpdate(@Param("shopId") Long shopId, @Param("userId") Long userId);

    /** 按店铺和用户读取员工授权。 */
    @Select("SELECT * FROM shop_staff_grants WHERE shop_id = #{shopId} AND user_id = #{userId}")
    ShopStaffGrant select(@Param("shopId") Long shopId, @Param("userId") Long userId);

    /** 按用户 ID 顺序列出店铺的员工授权记录。 */
    @Select("SELECT * FROM shop_staff_grants WHERE shop_id = #{shopId} ORDER BY user_id")
    List<ShopStaffGrant> list(@Param("shopId") Long shopId);

    /** 为指定用户插入本店启用的员工授权。 */
    @Insert("INSERT INTO shop_staff_grants (shop_id,user_id,can_catalog,can_inventory,can_fulfillment,status,version,granted_by_user_id) " +
            "VALUES (#{shopId},#{userId},#{canCatalog},#{canInventory},#{canFulfillment},'ACTIVE',0,#{grantedByUserId})")
    int insert(ShopStaffGrant grant);

    /** 更新授权能力和授予人，启用授权并递增版本。 */
    @Update("UPDATE shop_staff_grants SET can_catalog=#{canCatalog},can_inventory=#{canInventory}," +
            "can_fulfillment=#{canFulfillment},status='ACTIVE',version=version+1,granted_by_user_id=#{grantedByUserId}," +
            "granted_at=CURRENT_TIMESTAMP(3),revoked_by_user_id=NULL,revoked_at=NULL " +
            "WHERE shop_id=#{shopId} AND user_id=#{userId}")
    int grant(ShopStaffGrant grant);

    /** 撤销指定用户在本店的有效授权并记录操作者。 */
    @Update("UPDATE shop_staff_grants SET status='REVOKED',version=version+1,revoked_by_user_id=#{actorId}," +
            "revoked_at=CURRENT_TIMESTAMP(3) WHERE shop_id=#{shopId} AND user_id=#{userId} AND status='ACTIVE'")
    int revoke(@Param("shopId") Long shopId, @Param("userId") Long userId, @Param("actorId") Long actorId);

    /** 撤销指定店铺全部有效员工授权并记录操作者。 */
    @Update("UPDATE shop_staff_grants SET status='REVOKED',version=version+1,revoked_by_user_id=#{actorId}," +
            "revoked_at=CURRENT_TIMESTAMP(3) WHERE shop_id=#{shopId} AND status='ACTIVE'")
    int revokeShop(@Param("shopId") Long shopId, @Param("actorId") Long actorId);
}
