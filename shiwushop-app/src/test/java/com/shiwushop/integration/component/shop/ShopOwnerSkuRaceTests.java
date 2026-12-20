package com.shiwushop.integration.component.shop;

import com.shiwushop.product.dto.sku.MerchantSkuUpdateDTO;
import com.shiwushop.user.dto.user.RegisterDTO;
import com.shiwushop.product.entity.category.Category;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.product.entity.status.ProductStatus;
import com.shiwushop.product.mapper.category.CategoryMapper;
import com.shiwushop.product.mapper.product.ProductMapper;
import com.shiwushop.product.mapper.product.SkuMapper;
import com.shiwushop.merchant.mapper.shop.ShopMapper;
import com.shiwushop.product.service.ProductService;
import com.shiwushop.merchant.service.ShopService;
import com.shiwushop.user.service.RegisterService;
import com.shiwushop.common.captcha.CaptchaProofStore;
import com.shiwushop.support.TestRegistration;
import com.shiwushop.product.mapper.product.InventoryMovementMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

@SpringBootTest
class ShopOwnerSkuRaceTests {
    @Autowired
    private CaptchaProofStore proofs;
    @Autowired
    private RegisterService users;
    @Autowired
    private ShopService shops;
    @Autowired
    private ProductService products;
    @Autowired
    private ShopMapper shopMapper;
    @Autowired
    private CategoryMapper categories;
    @Autowired
    private ProductMapper productMapper;
    @MockitoSpyBean
    private SkuMapper skus;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private InventoryMovementMapper movements;
    private Long oldOwner;
    private Long newOwner;
    private final Shop shop = new Shop();
    private final Category category = new Category();
    private final Product product = new Product();
    private final Sku sku = new Sku();

    @BeforeEach
    void prepare() {
        oldOwner = user("MERCHANT");
        newOwner = user("USER");
        shop.setName("青禾家居店" + oldOwner);
        shop.setOwnerUserId(oldOwner);
        shop.setEnabled(1);
        shopMapper.insert(shop);
        category.setName("家居收纳" + oldOwner);
        category.setLevel(1);
        category.setVisible(1);
        category.setSortOrder(0);
        categories.insert(category);
        product.setShopId(shop.getId());
        product.setCategoryId(category.getId());
        product.setName("桌面收纳盒");
        product.setStatus(ProductStatus.DRAFT);
        productMapper.insert(product);
        sku.setProductId(product.getId());
        sku.setOptionSignature("a".repeat(64));
        sku.setPrice(new BigDecimal("10.00"));
        sku.setStock(3);
        skus.insert(sku);
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM outbox_events WHERE aggregate_type='PRODUCT' AND aggregate_id=?", product.getId());
        jdbc.update("DELETE FROM inventory_movements WHERE sku_id=?", sku.getId());
        jdbc.update("DELETE FROM skus WHERE id=?", sku.getId());
        jdbc.update("DELETE FROM products WHERE id=?", product.getId());
        jdbc.update("DELETE FROM shops WHERE id=?", shop.getId());
        jdbc.update("DELETE FROM categories WHERE id=?", category.getId());
        jdbc.update("DELETE FROM user_accounts WHERE user_id IN (?,?)", oldOwner, newOwner);
        jdbc.update("DELETE FROM users WHERE id IN (?,?)", oldOwner, newOwner);
    }

    @Test
    void lostMovementRollsBackPriceStockAndRevision() {
        Long id = product.getId();
        Long revision = productMapper.selectById(id).getRevision();
        doReturn(0).when(movements).insertMerchantAdjust(eq(sku.getId()), eq(1), eq(4), anyString());
        var update = new MerchantSkuUpdateDTO();
        update.setPrice(new BigDecimal("12.00"));
        update.setStock(4);
        assertThrows(IllegalStateException.class, () -> products.updateMerchantSku(oldOwner, id, sku.getId(), update));
        Sku current = skus.selectById(sku.getId());
        assertEquals(3, current.getStock());
        assertEquals(new BigDecimal("10.00"), current.getPrice());
        assertEquals(revision, productMapper.selectById(id).getRevision());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE sku_id=?",
                Integer.class, sku.getId()));
    }

    @Test
    void transferWaitsForAlreadyAuthorizedSkuUpdate() throws Exception {

        CountDownLatch checkedOwner = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        doAnswer(call -> {
            checkedOwner.countDown();
            assertTrue(proceed.await(10, TimeUnit.SECONDS));
            return sku;
        }).when(skus).selectForUpdate(sku.getId());
        try (var workers = Executors.newFixedThreadPool(2)) {
            MerchantSkuUpdateDTO update = new MerchantSkuUpdateDTO();
            update.setPrice(new BigDecimal("12.00"));
            update.setStock(4);
            var pending = workers.submit(
                    () -> products.updateMerchantSku(oldOwner, product.getId(), sku.getId(), update));
            assertTrue(checkedOwner.await(10, TimeUnit.SECONDS));
            CountDownLatch transferStarted = new CountDownLatch(1);
            var transfer = workers.submit(() -> {
                transferStarted.countDown();
                return shops.changeOwner(shop.getId(), newOwner);
            });
            assertTrue(transferStarted.await(10, TimeUnit.SECONDS));
            proceed.countDown();
            pending.get(10, TimeUnit.SECONDS);
            transfer.get(10, TimeUnit.SECONDS);
            assertEquals(newOwner, shopMapper.selectById(shop.getId()).getOwnerUserId());
            assertEquals(new BigDecimal("12.00"), skus.selectById(sku.getId()).getPrice());
        } finally {
            proceed.countDown();
        }
    }

    private Long user(String role) {
        String name = "owner_" + UUID.randomUUID().toString().replace("-", "");
        TestRegistration.register(users, proofs, new RegisterDTO(name, "Shop123!", null));
        jdbc.update("UPDATE user_accounts SET role=? WHERE username=?", role, name);
        return jdbc.queryForObject("SELECT user_id FROM user_accounts WHERE username=?", Long.class, name);
    }
}
