package com.shiwushop.integration.component.product;

import com.shiwushop.support.TestRegistration;
import com.shiwushop.common.BusinessException;
import com.shiwushop.product.dto.sku.MerchantSkuCreateDTO;
import com.shiwushop.product.dto.sku.MerchantSkuUpdateDTO;
import com.shiwushop.product.service.ProductService;

import com.shiwushop.product.entity.status.ProductStatus;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shiwushop.product.entity.category.Category;
import com.shiwushop.product.entity.product.Product;
import com.shiwushop.product.entity.product.ProductOption;
import com.shiwushop.product.entity.product.ProductOptionValue;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.product.entity.product.Sku;
import com.shiwushop.user.dto.user.RegisterDTO;
import com.shiwushop.product.mapper.category.CategoryMapper;
import com.shiwushop.product.mapper.product.ProductMapper;
import com.shiwushop.product.mapper.product.ProductOptionMapper;
import com.shiwushop.product.mapper.product.ProductOptionValueMapper;
import com.shiwushop.merchant.mapper.shop.ShopMapper;
import com.shiwushop.product.mapper.product.SkuMapper;
import com.shiwushop.user.service.RegisterService;
import org.junit.jupiter.api.Test;
import com.shiwushop.common.captcha.CaptchaProofStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.shiwushop.support.MockLogin.withMockLogin;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MerchantProductOptionsTests {
    @Autowired
    private CaptchaProofStore registrationProofs;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private RegisterService userService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ShopMapper shopMapper;
    @Autowired
    private CategoryMapper categoryMapper;
    @Autowired
    private ProductMapper productMapper;
    @Autowired
    private ProductOptionMapper optionMapper;
    @Autowired
    private ProductOptionValueMapper valueMapper;
    @Autowired
    private SkuMapper skuMapper;

    @Autowired
    private ProductService products;

    private final ObjectMapper om = new ObjectMapper();

    @Test
    void ownerReplacesOptionsAndReceivesValueIdsInInputOrder() throws Exception {
        Long owner = user("MERCHANT");
        Product product = product(shop(owner));
        ProductOption old = option(product, "旧规格", 0);
        value(old, "旧值", 0);

        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session(owner))).contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("options", List.of(
                                Map.of("name", "颜色", "values", List.of("白色", "黑色")),
                                Map.of("name", "容量", "values", List.of("128GB", "256GB")))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").isNumber())
                .andExpect(jsonPath("$.data[0].name").value("颜色"))
                .andExpect(jsonPath("$.data[0].values[0].id").isNumber())
                .andExpect(jsonPath("$.data[0].values[0].value").value("白色"))
                .andExpect(jsonPath("$.data[0].values[1].value").value("黑色"))
                .andExpect(jsonPath("$.data[1].name").value("容量"))
                .andExpect(jsonPath("$.data[1].values[0].value").value("128GB"));

        List<ProductOption> options = optionMapper.selectList(
                new LambdaQueryWrapper<ProductOption>()
                        .eq(ProductOption::getProductId, product.getId())
                        .orderByAsc(ProductOption::getSortOrder));
        assertEquals(2, options.size());
        assertEquals("颜色", options.get(0).getName());
        assertEquals(0, options.get(0).getSortOrder());
        assertEquals("容量", options.get(1).getName());
        assertEquals(1, options.get(1).getSortOrder());
        assertEquals(0, valueMapper.selectCount(new LambdaQueryWrapper<ProductOptionValue>()
                .eq(ProductOptionValue::getOptionId, old.getId())));
    }

    @Test
    void requiresOwnerAndRejectsReplacementAfterSkuExists() throws Exception {
        Long owner = user("MERCHANT");
        Product product = product(shop(owner));
        ProductOption existing = option(product, "颜色", 0);
        value(existing, "白色", 0);
        String body = oneOption("容量", List.of("128GB"));

        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session(user("MERCHANT"))))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());

        Sku sku = new Sku();
        sku.setProductId(product.getId());
        sku.setOptionSignature("0000000000000000000000000000000000000000000000000000000000000000");
        sku.setPrice(new BigDecimal("19.90"));
        sku.setStock(1);
        skuMapper.insert(sku);
        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session(owner)))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        assertEquals(1, optionMapper.selectCount(new LambdaQueryWrapper<ProductOption>()
                .eq(ProductOption::getProductId, product.getId())));
    }

    @Test
    void rejectsDuplicateAndEmptyOptionsWithoutChangingSavedOptions() throws Exception {
        Long owner = user("MERCHANT");
        Product product = product(shop(owner));
        ProductOption existing = option(product, "旧规格", 0);
        MockHttpSession session = session(owner);

        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session)).contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("options", List.of(
                                Map.of("name", "颜色", "values", List.of("白色")),
                                Map.of("name", " 颜色 ", "values", List.of("黑色")))))))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session)).contentType(MediaType.APPLICATION_JSON)
                        .content(oneOption("颜色", List.of("白色", " 白色 "))))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session)).contentType(MediaType.APPLICATION_JSON)
                        .content(oneOption("颜色", List.of())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/merchant/products/{id}/options", product.getId())
                        .with(withMockLogin(session)).contentType(MediaType.APPLICATION_JSON)
                        .content(om.writeValueAsString(Map.of("options", List.of()))))
                .andExpect(status().isBadRequest());
        assertEquals("旧规格", optionMapper.selectById(existing.getId()).getName());
    }

    @Test
    void merchantPageLoadsBrandInThePageQuery() {
        Long owner = user("MERCHANT");
        Shop shop = shop(owner);
        for (int i = 0; i < 19; i++)
            product(shop);
        Product newest = product(shop);
        String brand = "青橙" + shop.getId();
        jdbcTemplate.update("INSERT INTO brands(name,enabled) VALUES (?,1)", brand);
        Long brandId = jdbcTemplate.queryForObject("SELECT id FROM brands WHERE name=?", Long.class, brand);
        productMapper.insertBrand(newest.getId(), brandId);

        int before = selectCount();
        var page = products.listMerchantProducts(owner, shop.getId(), 1, 20);
        int reads = selectCount() - before;
        assertEquals(20, page.getTotal());
        assertEquals(20, page.getItems().size());
        assertEquals(newest.getId(), page.getItems().getFirst().getId());
        assertEquals(brandId, page.getItems().getFirst().getBrandId());
        assertNull(page.getItems().getLast().getBrandId());
        System.out.printf("SQL merchant product page 20 products=%d%n", reads);
        assertTrue(reads > 0 && reads <= 4, "商家商品页 SELECT 次数 " + reads);
    }

    private int selectCount() {
        return jdbcTemplate.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (rs, row) -> rs.getInt(2));
    }

    @Test
    void twelveSkuCombinationsHaveIndependentStockPriceAndRevision() {
        Long owner = user("MERCHANT");
        Product product = product(shop(owner));
        Long id = product.getId();
        ProductOption color = option(product, "颜色", 1);
        ProductOption capacity = option(product, "存储", 2);
        ProductOption kit = option(product, "套装", 3);
        var colors = List.of(value(color, "白", 1), value(color, "黑", 2));
        var sizes = List.of(value(capacity, "128G", 1), value(capacity, "256G", 2), value(capacity, "512G", 3));
        var kits = List.of(value(kit, "单机", 1), value(kit, "充电套装", 2));
        var create = new MerchantSkuCreateDTO();
        Long sku = null;
        for (int i = 0; i < 12; i++) {
            Long c = colors.get(i / 6);
            Long size = sizes.get(i / 2 % 3);
            Long bundle = kits.get(i % 2);
            create.setOptionValueIds(List.of(bundle, c, size));
            create.setPrice(BigDecimal.valueOf(1999 + i * 100));
            create.setStock(i + 1);
            var created = products.createMerchantSku(owner, id, create);
            assertEquals(List.of(c, size, bundle), created.getOptionValueIds());
            sku = created.getId();
        }
        var detail = products.merchantDetail(owner, id);
        assertEquals(12, detail.getSkus().size());
        assertEquals(12, detail.getSkus().stream().map(row -> row.getPrice()).distinct().count());

        products.updateSkuStock(owner, id, sku, 12);
        products.updateSkuStock(owner, id, sku, 16);
        var edit = new MerchantSkuUpdateDTO();
        edit.setPrice(new BigDecimal("3099.00"));
        edit.setStock(11);
        products.updateMerchantSku(owner, id, sku, edit);
        assertEquals(detail.getRevision(), productMapper.selectById(id).getRevision());
        edit.setPrice(new BigDecimal("3199.00"));
        products.updateMerchantSku(owner, id, sku, edit);
        assertEquals(detail.getRevision() + 1, productMapper.selectById(id).getRevision());
        assertEquals(11, skuMapper.selectById(sku).getStock());
        assertEquals(List.of(4, -5), jdbcTemplate.queryForList("""
                SELECT delta FROM inventory_movements WHERE sku_id=? AND reason='MERCHANT_ADJUST' ORDER BY id
                """, Integer.class, sku));

        create.setOptionValueIds(List.of(colors.getLast(), sizes.getLast(), kits.getLast()));
        assertEquals(409, assertThrows(BusinessException.class, () -> products.createMerchantSku(owner, id, create)).getCode());
    }

    private String oneOption(String name, List<String> values) {
        return om.writeValueAsString(Map.of("options", List.of(
                Map.of("name", name, "values", values))));
    }

    private MockHttpSession session(Long user) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("userId", user);
        return session;
    }

    private Long user(String role) {
        String username = "merchant_" + UUID.randomUUID().toString().replace("-", "");
        TestRegistration.register(userService, registrationProofs, new RegisterDTO(username, "Shop123!", null));
        jdbcTemplate.update("UPDATE user_accounts SET role = ? WHERE username = ?", role, username);
        return jdbcTemplate.queryForObject("SELECT user_id FROM user_accounts WHERE username = ?", Long.class,
                username);
    }

    private Shop shop(Long owner) {
        Shop shop = new Shop();
        shop.setOwnerUserId(owner);
        shop.setName("店铺-" + UUID.randomUUID());
        shop.setEnabled(1);
        shopMapper.insert(shop);
        return shop;
    }

    private Product product(Shop shop) {
        Category root = new Category();
        root.setName("一级-" + UUID.randomUUID());
        root.setLevel(1);
        root.setVisible(1);
        root.setSortOrder(0);
        categoryMapper.insert(root);
        Category child = new Category();
        child.setName("二级-" + UUID.randomUUID());
        child.setParentId(root.getId());
        child.setLevel(2);
        child.setVisible(1);
        child.setSortOrder(0);
        categoryMapper.insert(child);

        Product product = new Product();
        product.setShopId(shop.getId());
        product.setCategoryId(child.getId());
        product.setName("商品-" + UUID.randomUUID());
        product.setStatus(ProductStatus.DRAFT);
        productMapper.insert(product);
        return product;
    }

    private ProductOption option(Product product, String name, int sortOrder) {
        ProductOption option = new ProductOption();
        option.setProductId(product.getId());
        option.setName(name);
        option.setSortOrder(sortOrder);
        optionMapper.insert(option);
        return option;
    }

    private Long value(ProductOption option, String name, int sortOrder) {
        ProductOptionValue value = new ProductOptionValue();
        value.setOptionId(option.getId());
        value.setValueName(name);
        value.setSortOrder(sortOrder);
        valueMapper.insert(value);
        return value.getId();
    }
}
