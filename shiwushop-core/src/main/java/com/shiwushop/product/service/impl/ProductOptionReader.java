package com.shiwushop.product.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shiwushop.product.entity.product.ProductOption;
import com.shiwushop.product.entity.product.ProductOptionValue;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.product.mapper.product.ProductOptionMapper;
import com.shiwushop.product.mapper.product.ProductOptionValueMapper;
import com.shiwushop.product.mapper.product.SkuOptionValueMapper;
import com.shiwushop.product.vo.product.ProductOptionVO;
import com.shiwushop.product.vo.product.ProductOptionValueVO;
import com.shiwushop.product.vo.query.product.SkuOptionValueRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;

/** 公开详情和商家详情共用选项装载规则，避免两边展示的规格不一致。 */
@Component
@RequiredArgsConstructor
class ProductOptionReader {
    /** 持久化商品的规格维度，例如颜色或容量。 */
    private final ProductOptionMapper optionMapper;
    /** 持久化商品规格维度下的可选值。 */
    private final ProductOptionValueMapper valueMapper;
    /** 保存 SKU 与商品规格选项值之间的关联。 */
    private final SkuOptionValueMapper skuOptionValueMapper;

    /**
     * 按配置顺序读取商品规格项，再批量读取对应规格值。
     * 公开详情和商家详情共用此映射，保持同一商品的规格展示一致。
     */
    List<ProductOptionVO> loadOptions(Long productId) {
        List<ProductOption> options = optionMapper.selectList(
                new LambdaQueryWrapper<ProductOption>()
                        .eq(ProductOption::getProductId, productId)
                        .orderByAsc(ProductOption::getSortOrder, ProductOption::getId));
        if (options.isEmpty())
            return List.of();
        Map<Long, List<ProductOptionValueVO>> values = new HashMap<>();
        for (ProductOptionValue value : valueMapper.selectList(
                new LambdaQueryWrapper<ProductOptionValue>()
                        .in(ProductOptionValue::getOptionId, options.stream().map(ProductOption::getId).toList())
                        .orderByAsc(ProductOptionValue::getSortOrder, ProductOptionValue::getId))) {
            values.computeIfAbsent(value.getOptionId(), ignored -> new ArrayList<>())
                    .add(new ProductOptionValueVO(value.getId(), value.getValueName()));
        }
        return options.stream().map(option -> new ProductOptionVO(
                option.getId(), option.getName(), values.getOrDefault(option.getId(), List.of()))).toList();
    }

    /**
     * 批量读取每个 SKU 所选的规格值，按 SKU ID 归组。
     * 每批最多 200 个 ID，避免大量 SKU 形成过长的 SQL IN 列表。
     */
    Map<Long, List<Long>> loadSkuValueIds(List<Sku> skus) {
        Map<Long, List<Long>> values = new HashMap<>();
        List<Long> ids = skus.stream().map(Sku::getId).toList();
        // 控制 IN 列表大小，详情包含大量 SKU 时仍按少量批次读取。
        for (int start = 0; start < ids.size(); start += 200) {
            for (SkuOptionValueRow row : skuOptionValueMapper.selectSkuValues(
                    ids.subList(start, Math.min(start + 200, ids.size())))) {
                values.computeIfAbsent(row.getSkuId(), ignored -> new ArrayList<>()).add(row.getValueId());
            }
        }
        return values;
    }
}
