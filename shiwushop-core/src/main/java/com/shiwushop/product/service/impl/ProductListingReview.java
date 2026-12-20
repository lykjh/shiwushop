package com.shiwushop.product.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.product.dto.product.ProductListingDecisionDTO;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.ProductListingSubmission;
import com.shiwushop.product.entity.status.ProductStatus;
import com.shiwushop.product.mapper.product.ProductListingSubmissionMapper;
import com.shiwushop.product.mapper.product.ProductMapper;
import com.shiwushop.product.service.CategoryService;
import com.shiwushop.product.vo.product.ProductListingVO;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/** 入口负责授权与按店铺、商品顺序加锁。提交与审批共用同一套上架条件。 */
@Component
@RequiredArgsConstructor
class ProductListingReview {
    private final ProductMapper productMapper;
    private final ProductListingSubmissionMapper listingSubmissions;
    private final CategoryService categoryService;
    private final Clock businessClock;

    ProductListingVO submit(Long userId, Product product, Shop shop) {
        Long productId = product.getId();
        Long revision = product.getRevision();
        if (product.getStatus() == ProductStatus.PENDING_REVIEW)
            return new ProductListingVO(productId, revision, product.getStatus().name(), null);
        if (product.getStatus() != ProductStatus.DRAFT && product.getStatus() != ProductStatus.OFF_SALE)
            throw new BusinessException(409, "当前商品不可提交审核");
        validateReadyForSale(product, shop);
        ProductListingSubmission submission = new ProductListingSubmission();
        submission.setProductId(productId);
        submission.setRevision(revision);
        submission.setStatus("PENDING");
        submission.setSubmittedByUserId(userId);
        submission.setSubmittedAt(LocalDateTime.now(businessClock));
        try {
            listingSubmissions.insert(submission);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "当前修订号已提交审核", e);
        }
        productMapper.update(null, new LambdaUpdateWrapper<Product>().eq(Product::getId, productId)
                .set(Product::getStatus, ProductStatus.PENDING_REVIEW));

        BusinessEventLog.committed("product", "listing_submitted", "product", productId);
        return new ProductListingVO(productId, revision, ProductStatus.PENDING_REVIEW.name(), null);
    }

    ProductListingVO decide(Long reviewerId, Product product, Shop shop, ProductListingDecisionDTO decision) {
        Long productId = product.getId();
        ProductListingSubmission submission = listingSubmissions.selectForUpdate(productId, decision.revision());
        if (submission == null)
            throw new BusinessException(409, "商品尚未提交审核");
        String result = decision.approved() ? "APPROVED" : "REJECTED";
        if (result.equals(submission.getStatus()))
            return new ProductListingVO(productId, decision.revision(), product.getStatus().name(), submission.getReason());
        if (!"PENDING".equals(submission.getStatus()))
            throw new BusinessException(409, "商品已审核");
        if (product.getStatus() != ProductStatus.PENDING_REVIEW)
            throw new BusinessException(409, "商品状态已变化");
        if (!decision.approved() && (decision.reason() == null || decision.reason().isBlank()))
            throw new BusinessException(400, "驳回原因不能为空");
        if (decision.approved())
            validateReadyForSale(product, shop);
        ProductStatus next = decision.approved() ? ProductStatus.ON_SALE : ProductStatus.REJECTED;
        productMapper.update(null, new LambdaUpdateWrapper<Product>().eq(Product::getId, productId)
                .set(Product::getStatus, next));
        submission.setStatus(result);
        submission.setReviewedByUserId(reviewerId);
        submission.setReviewedAt(LocalDateTime.now(businessClock));
        submission.setReason(decision.reason());
        listingSubmissions.updateById(submission);

        BusinessEventLog.committed("product", "listing_" + result.toLowerCase(), "product", productId);
        return new ProductListingVO(productId, decision.revision(), next.name(), decision.reason());
    }

    private void validateReadyForSale(Product product, Shop shop) {
        if (!shop.isTradingEnabled(LocalDate.now(businessClock)))
            throw new BusinessException(409, "店铺已暂停营业");
        if (categoryService.detail(product.getCategoryId()).getLevel() < 2)
            throw new BusinessException(409, "商品不能归属一级分类");

        var facts = productMapper.listingFacts(product.getId());
        if (facts.unavailableBrand())
            throw new BusinessException(409, "品牌不可用");
        if (product.getName() == null || product.getName().isBlank() || !facts.hasSingleCover())
            throw new BusinessException(409, "商品资料不完整");
        if (!facts.hasValidSku())
            throw new BusinessException(409, "商品缺少有效SKU");
    }
}
