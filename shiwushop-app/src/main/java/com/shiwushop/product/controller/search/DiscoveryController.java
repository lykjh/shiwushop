package com.shiwushop.product.controller.search;

import com.shiwushop.common.BusinessException;
import com.shiwushop.common.Result;
import com.shiwushop.common.auth.SessionUser;
import com.shiwushop.product.search.DiscoveryPage;
import com.shiwushop.product.search.DiscoveryQuery;
import com.shiwushop.product.search.DiscoveryService;
import com.shiwushop.product.search.DiscoveryRefresh;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/discovery/products")
@RequiredArgsConstructor
public class DiscoveryController {
    /** 查询商品发现列表并核对搜索结果当前的商品状态。 */
    private final DiscoveryService discovery;

    /**
     * 按关键词和商品筛选条件返回发现页，使用服务生成的不透明游标翻页。
     * 拒绝页码和商品 ID 游标参数，防止客户端混用不同的翻页规则。
     */
    @GetMapping
    public Result<DiscoveryPage> list(@RequestParam(required = false) String q,
                                      @RequestParam(required = false) Long categoryId,
                                      @RequestParam(required = false) Long brandId,
                                      @RequestParam(required = false) Long shopId,
                                      @RequestParam(required = false) BigDecimal minPrice,
                                      @RequestParam(required = false) BigDecimal maxPrice,
                                      @RequestParam(defaultValue = "20") int size,
                                      @RequestParam(required = false) String cursor,
                                      HttpServletRequest request) {
        if (request.getParameterMap().containsKey("page")
                || request.getParameterMap().containsKey("afterId")) {
            throw new BusinessException(400, "商品发现接口只支持不透明游标");
        }
        return Result.success(discovery.list(new DiscoveryQuery(q, categoryId, brandId, shopId,
                minPrice, maxPrice, size), cursor, SessionUser.currentId(request)));
    }

    /** 根据候选商品 ID 和当前筛选条件刷新其展示状态，供已加载页面更新商品卡片。 */
    @GetMapping("/refresh")
    public Result<DiscoveryRefresh> refresh(@RequestParam List<Long> ids,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) Long categoryId,
                                            @RequestParam(required = false) Long brandId,
                                            @RequestParam(required = false) Long shopId,
                                            @RequestParam(required = false) BigDecimal minPrice,
                                            @RequestParam(required = false) BigDecimal maxPrice) {
        return Result.success(discovery.refresh(ids, new DiscoveryQuery(q, categoryId, brandId, shopId,
                minPrice, maxPrice, 20)));
    }
}
