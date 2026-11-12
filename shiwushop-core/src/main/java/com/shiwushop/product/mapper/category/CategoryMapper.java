package com.shiwushop.product.mapper.category;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shiwushop.product.entity.category.Category;
import org.apache.ibatis.annotations.Select;

/** 持久化商品分类，并提供分类树变更的互斥锁。 */
public interface CategoryMapper extends BaseMapper<Category> {
    // 分类结构变更共用一行数据库锁，跨应用实例串行检查父链。
    /** 锁定首个分类记录，作为分类树变更的共同加锁点。 */
    @Select("SELECT id FROM categories ORDER BY id LIMIT 1 FOR UPDATE")
    Long lockTree();
}
