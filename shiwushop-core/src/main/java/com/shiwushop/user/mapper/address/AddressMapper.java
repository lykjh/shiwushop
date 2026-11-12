package com.shiwushop.user.mapper.address;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shiwushop.user.entity.address.Address;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/** 持久化买家收货地址，并协调默认地址与最近使用记录。 */
public interface AddressMapper extends BaseMapper<Address> {
    /** 查询属于指定用户且未软删除的收货地址。 */
    default Address selectOwnedActive(Long userId, Long addressId) {
        return selectOne(new LambdaQueryWrapper<Address>()
                .eq(Address::getId, addressId)
                .eq(Address::getUserId, userId)
                .isNull(Address::getDeletedAt));
    }

    /** 锁定用户行以协调同一用户的地址更新。 */
    @Select("SELECT id FROM users WHERE id = #{userId} FOR UPDATE")
    Long lockUser(@Param("userId") Long userId);

    /** 清除该用户未删除地址上的当前默认标记。 */
    @Update("UPDATE addresses SET is_default = 0 WHERE user_id = #{userId} AND deleted_at IS NULL AND is_default = 1")
    int clearDefault(@Param("userId") Long userId);

    /** 读取该用户仍有效的默认地址 ID。 */
    @Select("SELECT id FROM addresses WHERE user_id = #{userId} AND deleted_at IS NULL AND is_default = 1 LIMIT 1")
    Long selectDefaultId(@Param("userId") Long userId);

    /** 按最近使用、创建时间和 ID 选出优先地址。 */
    @Select("SELECT id FROM addresses WHERE user_id = #{userId} AND deleted_at IS NULL "
            + "ORDER BY last_used_at DESC, created_at DESC, id DESC LIMIT 1")
    Long selectPreferredId(@Param("userId") Long userId);

    /** 仅将该用户未删除的指定地址设为默认。 */
    @Update("UPDATE addresses SET is_default = 1 WHERE id = #{id} AND user_id = #{userId} AND deleted_at IS NULL")
    int setDefault(@Param("userId") Long userId, @Param("id") Long id);

    /** 仅更新该用户未删除的指定地址的最近使用时间。 */
    @Update("UPDATE addresses SET last_used_at = #{usedAt} WHERE id = #{id} AND user_id = #{userId} AND deleted_at IS NULL")
    int markUsed(@Param("userId") Long userId, @Param("id") Long id, @Param("usedAt") LocalDateTime usedAt);
}
