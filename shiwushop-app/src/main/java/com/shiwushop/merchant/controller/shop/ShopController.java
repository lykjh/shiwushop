package com.shiwushop.merchant.controller.shop;

import com.shiwushop.merchant.vo.shop.ShopDetailVO;
import com.shiwushop.merchant.vo.shop.ShopPageVO;

import com.shiwushop.common.Result;
import com.shiwushop.merchant.service.ShopService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/shops")
@RequiredArgsConstructor
public class ShopController {
    /** 处理店铺的公开读取、管理及归属变更。 */
    private final ShopService shopService;

    /** 按可选分类筛选公开店铺，并使用页码和每页条数返回一页结果。 */
    @GetMapping
    public Result<ShopPageVO> list(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.success(shopService.publicList(categoryId, page, size));
    }

    /** 按 ID 查询店铺资料及其公开分类；服务层校验 ID 和店铺是否存在。 */
    @GetMapping("/{id}")
    public Result<ShopDetailVO> detail(@PathVariable Long id) {
        return Result.success(shopService.publicDetail(id));
    }
}
