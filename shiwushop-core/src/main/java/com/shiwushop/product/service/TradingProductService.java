package com.shiwushop.product.service;

import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.product.vo.query.product.CheckoutBinding;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.Sku;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 交易使用的商品快照、规格和可售性；商品表查询留在商品模块。 */
public interface TradingProductService {
    /** 按 ID 读取交易流程所需的 SKU 记录。 */
    Sku findSku(Long skuId);

    /** 加入调用方事务；锁在结算提交或回滚时一起释放。 */
    Sku lockSku(Long skuId);

    /** 仅查 SKU、商品和店铺的对应关系，不加载购物车规格和可售性。 */
    Map<Long, CheckoutBinding> skuBindings(Collection<Long> skuIds);

    /** 调用方按顺序锁好店铺后，按主键升序锁定现存 SKU。 */
    Map<Long, Sku> lockSkus(Collection<Long> skuIds);

    /** 活动池下单只核对 SKU 状态和价格，不修改普通库存。 */
    Sku shareSku(Long skuId);

    /** 按 ID 读取交易流程所需的商品记录。 */
    Product findProduct(Long productId);

    /** 调用方已在事务中锁住店铺；商品当前读须先于 SKU 行锁。 */
    Product requireMarketableProductForUpdate(Long shopId, Long productId);

    /** 不修改商品的下单流程使用共享当前读；调用方须先锁店铺。 */
    Product requireMarketableProductForShare(Long shopId, Long productId);

    /** 读取指定 SKU 已关联的规格选项名称。 */
    List<String> optionNames(Long skuId);

    /** 结合店铺、分类和库存状态返回指定数量不可购买的原因，可购买时返回空值。 */
    String unavailableReason(Sku sku, Product product, int quantity);

    /** 同一事务中，先锁店铺，再锁结算请求、地址与购物车，最后锁商品和 SKU。 */
    CheckoutShops lockCheckoutShops(List<Long> skuIds);

    Map<Long, CartProduct> lockCheckoutProducts(CheckoutShops locked, Map<Long, Integer> quantities);

    record CheckoutShops(Map<Long, CheckoutBinding> bindings, Map<Long, Shop> shops) {}

    /** 批量装载商品、店铺、分类祖先及规格，不按购物车项逐条回源。 */
    Map<Long, CartProduct> cartProducts(Map<Long, Integer> quantities);

    /**
     * @param sku 商品的具体销售规格记录
     * @param product 关联的商品信息
     * @param ownerId 店铺当前持有人
     * @param optionNames SKU 已选定的规格选项名称
     * @param unavailableReason 当前不可参与、购买或处理的具体原因
     */
    record CartProduct(Sku sku, Product product, Long ownerId, List<String> optionNames, String unavailableReason) {
    }
}
