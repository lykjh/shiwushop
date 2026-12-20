package com.shiwushop.integration.component.shipment;

import com.shiwushop.support.TestRegistration;

import com.shiwushop.user.dto.user.RegisterDTO;
import com.shiwushop.common.privacy.PrivacyCipher;
import com.shiwushop.trade.dto.shipment.ShipmentCreateDTO;
import com.shiwushop.trade.dto.shipment.ShipmentPackageCreateDTO;
import com.shiwushop.trade.vo.shipment.ShipmentVO;
import com.shiwushop.trade.entity.order.Order;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.trade.entity.shipment.Shipment;
import com.shiwushop.trade.entity.status.OrderStatus;
import com.shiwushop.trade.entity.status.ShipmentStatus;
import com.shiwushop.trade.mapper.order.OrderMapper;

import com.shiwushop.merchant.mapper.shop.ShopMapper;
import com.shiwushop.trade.mapper.shipment.ShipmentMapper;
import com.shiwushop.trade.service.ShipmentService;
import com.shiwushop.user.service.RegisterService;
import org.apache.ibatis.session.SqlSession;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.shiwushop.support.MockLogin.withMockLogin;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"shop.privacy.key-v1-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "shop.shipment.simulation-enabled=true"})
@AutoConfigureMockMvc
@Transactional
class ShipmentFlowTests {
    @Autowired
    private CaptchaProofStore registrationProofs;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private RegisterService users;
    @Autowired
    private PrivacyCipher cipher;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private SqlSession sqlSession;
    @Autowired
    private ShopMapper shops;
    @Autowired
    private OrderMapper orders;
    @Autowired
    private ShipmentMapper shipments;
    @Autowired
    private ShipmentService shipmentService;

    @Test
    void shipmentQueriesStayBoundedForManyLinesAndPackages() {
        Long merchant = user("MERCHANT");
        Long buyer = user("USER");
        Shop shop = shop(merchant);
        Long shopId = shop.getId();
        Long whole = orderWithTwelveLines(shop, buyer);
        int before = selectCount();
        var single = shipmentService.ship(merchant, shopId, whole, new ShipmentCreateDTO("顺丰速运", "SF" + whole));
        int wholeReads = selectCount() - before;
        assertEquals(12, single.items().size());
        assertTrue(single.items().stream().allMatch(item -> item.quantity() == 2));

        Long split = orderWithTwelveLines(shop, buyer);
        var items = jdbc.query("SELECT id FROM order_items WHERE order_id=? ORDER BY id",
                (rs, row) -> new ShipmentPackageCreateDTO.Item(rs.getLong(1), 1), split);
        String key = UUID.randomUUID().toString();
        String tracking = "SF" + split;
        before = selectCount();
        var first = shipmentService.shipPackage(merchant, shopId, split,
                new ShipmentPackageCreateDTO(key, "顺丰速运", tracking, items.reversed()));
        int splitReads = selectCount() - before;
        assertEquals(items.stream().map(item -> new ShipmentVO.Item(item.orderItemId(), 1)).toList(), first.items());
        assertEquals(first, shipmentService.shipPackage(merchant, shopId, split,
                new ShipmentPackageCreateDTO(key, "顺丰速运", tracking, items)));

        var expected = new ArrayList<ShipmentVO>();
        expected.add(first);
        for (var item : items) {
            var parcel = shipmentService.shipPackage(merchant, shopId, split, new ShipmentPackageCreateDTO(
                    UUID.randomUUID().toString(), "顺丰速运", tracking + "-" + item.orderItemId(), List.of(item)));
            assertEquals(List.of(new ShipmentVO.Item(item.orderItemId(), 1)), parcel.items());
            expected.add(parcel);
        }
        before = selectCount();
        var buyerView = shipmentService.buyerPackages(buyer, split);
        int buyerReads = selectCount() - before;
        before = selectCount();
        var merchantView = shipmentService.merchantPackages(merchant, shopId, split);
        int merchantReads = selectCount() - before;
        assertEquals(expected, buyerView);
        assertEquals(expected, merchantView);
        System.out.printf("SQL shipments 12 lines whole=%d partial=%d 13 packages buyer=%d merchant=%d%n",
                wholeReads, splitReads, buyerReads, merchantReads);
        assertAll(
                () -> assertTrue(wholeReads > 0 && wholeReads <= 16, "整单 12 行 SELECT 次数 " + wholeReads),
                () -> assertTrue(splitReads > 0 && splitReads <= 16, "逐包 12 行 SELECT 次数 " + splitReads),
                () -> assertTrue(buyerReads > 0 && buyerReads <= 4, "买家 13 包 SELECT 次数 " + buyerReads),
                () -> assertTrue(merchantReads > 0 && merchantReads <= 5, "商家 13 包 SELECT 次数 " + merchantReads));
    }

    private Long orderWithTwelveLines(Shop shop, Long buyer) {
        Long id = order(shop, buyer, OrderStatus.PAID).getId();
        Long sku = jdbc.queryForObject("SELECT sku_id FROM order_items WHERE order_id=?", Long.class, id);
        jdbc.update("UPDATE orders SET total_amount=960 WHERE id=?", id);
        jdbc.update("UPDATE order_items SET quantity=2 WHERE order_id=?", id);
        for (int i = 1; i < 12; i++)
            orders.insertCheckoutItem(id, sku, "组合装" + i, "标准版", 2, new BigDecimal("40.00"));
        return id;
    }

    private int selectCount() {
        sqlSession.clearCache();
        return jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (rs, row) -> rs.getInt(2));
    }

    @Test
    void shipsOnceAndBuyerConfirmationIsIdempotent() throws Exception {
        Long merchant = user("MERCHANT");
        Long buyer = user("USER");
        Shop shop = shop(merchant);
        Order order = order(shop, buyer, OrderStatus.PAID);
        String path = "/merchant/shops/" + shop.getId() + "/orders/" + order.getId() + "/shipment";

        mvc.perform(get("/orders/{id}/shipment", order.getId()).with(withMockLogin(session(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("NOT_SHIPPED"));
        mvc.perform(post(path).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrierName\":\" 顺丰速运 \",\"trackingNo\":\" SF123 \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.carrierName").value("顺丰速运"))
                .andExpect(jsonPath("$.data.trackingNo").value("SF123"));
        mvc.perform(post(path).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrierName\":\"顺丰速运\",\"trackingNo\":\"SF123\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SHIPPED"));
        mvc.perform(post(path).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrierName\":\"顺丰速运\",\"trackingNo\":\"OTHER\"}"))
                .andExpect(status().isConflict());
        assertEquals(1,
                jdbc.queryForObject("SELECT COUNT(*) FROM shipments WHERE order_id=?", Integer.class, order.getId()));
        assertEquals(1,
                jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE action='SHIPMENT_CREATED' AND target_id=?",
                        Integer.class, shipments.selectByOrderId(order.getId()).getId()));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type='SHIPMENT' AND aggregate_id=?",
                Integer.class, shipments.selectByOrderId(order.getId()).getId()));

        mvc.perform(get(path).with(withMockLogin(session(merchant)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SHIPPED"));
        mvc.perform(post("/orders/{id}/shipment/confirm", order.getId()).with(withMockLogin(session(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.confirmSource").value("BUYER"));
        mvc.perform(post("/orders/{id}/shipment/confirm", order.getId()).with(withMockLogin(session(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.confirmSource").value("BUYER"));
        assertEquals(ShipmentStatus.CONFIRMED, shipments.selectByOrderId(order.getId()).getStatus());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_events WHERE action='SHIPMENT_CONFIRMED_BY_BUYER' AND target_id=?",
                Integer.class, shipments.selectByOrderId(order.getId()).getId()));
        assertEquals(OrderStatus.PAID, orders.selectById(order.getId()).getStatus());
    }

    @Test
    void onlySigningSchedulesAndRepeatedStepsDoNotChangeDeadline() throws Exception {
        Long merchant = user("MERCHANT");
        Long buyer = user("USER");
        Shop shop = shop(merchant);
        Order order = order(shop, buyer, OrderStatus.PAID);
        var parcel = shipmentService.ship(merchant, shop.getId(), order.getId(),
                new com.shiwushop.trade.dto.shipment.ShipmentCreateDTO("顺丰", "SF123"));
        Long id = parcel.shipmentId();
        assertNull(parcel.autoConfirmAt());
        jdbc.update("UPDATE shipments SET shipped_at=NOW()-INTERVAL 15 DAY WHERE id=?", id);
        assertTrue(shipmentService.confirmDue(id));
        assertEquals(ShipmentStatus.SHIPPED, shipments.selectById(id).getStatus());

        String route = "/merchant/shops/" + shop.getId() + "/orders/" + order.getId()
                + "/shipments/" + id + "/simulate-tracking";
        String signed = "{\"step\":\"SIGNED\"}";
        mvc.perform(post(route).with(withMockLogin(session(buyer))).contentType(MediaType.APPLICATION_JSON)
                        .content(signed)).andExpect(status().isNotFound());
        mvc.perform(post(route).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"step\":\"IN_TRANSIT\"}")).andExpect(status().isOk());
        assertFalse(shipmentService.dueShipmentIds().contains(id));
        mvc.perform(post(route).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content(signed)).andExpect(status().isOk());
        Shipment signedParcel = shipments.selectById(id);
        assertNotNull(signedParcel.getSimulatedInTransitAt());
        assertEquals(signedParcel.getCarrierSignedAt().plusDays(3), signedParcel.getAutoConfirmAt());
        assertFalse(shipmentService.confirmDue(id));
        mvc.perform(post(route).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content(signed)).andExpect(status().isOk());
        assertEquals(signedParcel.getCarrierSignedAt(), shipments.selectById(id).getCarrierSignedAt());
        assertEquals(signedParcel.getAutoConfirmAt(), shipments.selectById(id).getAutoConfirmAt());
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type='SHIPMENT' AND aggregate_id=?",
                Integer.class, id));
    }

    @Test
    void rejectsUnpaidForeignAndInvalidShipment() throws Exception {
        Long merchant = user("MERCHANT");
        Long outsider = user("MERCHANT");
        Long buyer = user("USER");
        Shop shop = shop(merchant);
        Order order = order(shop, buyer, OrderStatus.UNPAID);
        String path = "/merchant/shops/" + shop.getId() + "/orders/" + order.getId() + "/shipment";
        String body = "{\"carrierName\":\"顺丰\",\"trackingNo\":\"SF123\"}";

        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(withMockLogin(session(outsider))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mvc.perform(post(path).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        mvc.perform(post(path).with(withMockLogin(session(merchant))).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"carrierName\":\"  \",\"trackingNo\":\"SF123\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/orders/{id}/shipment", order.getId()).with(withMockLogin(session(merchant))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/orders/{id}/shipment/confirm", order.getId()).with(withMockLogin(session(buyer))))
                .andExpect(status().isConflict());
    }

    @Test
    void dueShipmentConfirmsOnlyOnceAndKeepsPaymentStatus() throws Exception {
        Long merchant = user("MERCHANT");
        Long buyer = user("USER");
        Shop shop = shop(merchant);
        Order order = order(shop, buyer, OrderStatus.PAID);
        shipmentService.ship(merchant, shop.getId(), order.getId(),
                new com.shiwushop.trade.dto.shipment.ShipmentCreateDTO("顺丰", "SF123"));
        Shipment shipment = shipments.selectByOrderId(order.getId());
        shipment.setShippedAt(LocalDateTime.now().minusDays(12));
        shipment.setCarrierSignedAt(shipment.getShippedAt().plusDays(1));
        shipment.setAutoConfirmAt(shipment.getCarrierSignedAt().plusDays(3));
        shipments.updateById(shipment);

        var deadline = shipments.selectById(shipment.getId()).getAutoConfirmAt();
        assertFalse(shipments.selectDueIds(deadline.minusSeconds(1), 50).contains(shipment.getId()));
        var due = shipments.selectDueIds(deadline.plusSeconds(7), 50);
        assertTrue(due.contains(shipment.getId()));
        var backlog = shipments.dueBacklog(deadline.plusSeconds(7));
        assertEquals(due.size(), backlog.overdueCount());
        assertEquals(7L, backlog.oldestSeconds());
        shipmentService.confirmDue(shipment.getId());
        shipmentService.confirmDue(shipment.getId());
        mvc.perform(post("/orders/{id}/shipment/confirm", order.getId()).with(withMockLogin(session(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.confirmSource").value("SYSTEM"));
        assertEquals(OrderStatus.PAID, orders.selectById(order.getId()).getStatus());
    }

    @Test
    void fullyRefundedOrderIsNotAutomaticallyConfirmed() {
        Long merchant = user("MERCHANT");
        Long buyer = user("USER");
        Shop shop = shop(merchant);
        Order order = order(shop, buyer, OrderStatus.PAID);
        shipmentService.ship(merchant, shop.getId(), order.getId(),
                new com.shiwushop.trade.dto.shipment.ShipmentCreateDTO("顺丰", "SF123"));
        Shipment shipment = shipments.selectByOrderId(order.getId());
        shipment.setShippedAt(LocalDateTime.now().minusDays(12));
        shipment.setCarrierSignedAt(shipment.getShippedAt().plusDays(1));
        shipment.setAutoConfirmAt(shipment.getCarrierSignedAt().plusDays(3));
        shipments.updateById(shipment);

        String tradeNo = UUID.randomUUID().toString();
        jdbc.update(
                "INSERT INTO payment_attempts (order_id,channel,out_trade_no,app_id,seller_id,amount,status,paid_at) " +
                        "VALUES (?,'ALIPAY_SANDBOX',?,'app','seller',40,'SUCCESS',NOW())", order.getId(), tradeNo);
        Long paymentId = jdbc.queryForObject("SELECT id FROM payment_attempts WHERE out_trade_no=?", Long.class,
                tradeNo);
        jdbc.update("INSERT INTO after_sale_cases (order_id,type,status,reason,refund_amount,requested_at) " +
                "VALUES (?,'REFUND_ONLY','REFUNDED','测试',40,NOW())", order.getId());
        Long caseId = jdbc.queryForObject("SELECT id FROM after_sale_cases WHERE order_id=?", Long.class,
                order.getId());
        Long itemId = jdbc.queryForObject("SELECT id FROM order_items WHERE order_id=?", Long.class,
                order.getId());
        jdbc.update("INSERT INTO after_sale_items(case_id,order_item_id,quantity,refund_amount,source_kind,"
                        + "source_shipment_id) VALUES (?,?,1,40,'SHIPMENT',?)",
                caseId, itemId, shipment.getId());
        jdbc.update(
                "INSERT INTO refund_attempts (case_id,payment_attempt_id,out_request_no,amount,status,requested_at,resolved_at) " +
                        "VALUES (?,?,?,40,'SUCCESS',NOW(),NOW())", caseId, paymentId, UUID.randomUUID().toString());

        assertFalse(shipmentService.dueShipmentIds().contains(shipment.getId()));
        var now = LocalDateTime.now();
        assertFalse(shipments.selectDueIds(now, 50).contains(shipment.getId()));
        var backlog = shipments.dueBacklog(now);
        assertEquals(0L, backlog.overdueCount());
        assertNull(backlog.oldestSeconds());
        shipmentService.confirmDue(shipment.getId());
        assertEquals(ShipmentStatus.SHIPPED, shipments.selectByOrderId(order.getId()).getStatus());
    }

    private Long user(String role) {
        String name = "shipment_" + UUID.randomUUID().toString().replace("-", "");
        TestRegistration.register(users, registrationProofs, new RegisterDTO(name, "Shop123!", null));
        jdbc.update("UPDATE user_accounts SET role=? WHERE username=?", role, name);
        return jdbc.queryForObject("SELECT user_id FROM user_accounts WHERE username=?", Long.class, name);
    }

    private Shop shop(Long merchant) {
        Shop shop = new Shop();
        shop.setOwnerUserId(merchant);
        shop.setName("物流店铺-" + UUID.randomUUID());
        shop.setEnabled(0);
        shops.insert(shop);
        return shop;
    }

    private Order order(Shop shop, Long buyer, OrderStatus status) {
        Order order = new Order();
        order.setUserId(buyer);
        order.setShopId(shop.getId());
        order.setTotalAmount(new BigDecimal("40.00"));
        order.setConsigneeCiphertext(cipher.encrypt(buyer, "orders:consignee", "张三"));
        order.setPhoneCiphertext(cipher.encrypt(buyer, "orders:phone", "13800138000"));
        order.setDetailCiphertext(cipher.encrypt(buyer, "orders:detail", "下单地址"));
        order.setProvince("北京市");
        order.setCity("北京市");
        order.setDistrict("海淀区");
        order.setShippingKeyVersion(1);
        order.setPayExpiresAt(LocalDateTime.now().plusMinutes(15));
        if (status == OrderStatus.PAID)
            order.setPaidAt(LocalDateTime.now());
        order.setStatus(status);
        orders.insert(order);
        String categoryName = "物流分类-" + UUID.randomUUID();
        jdbc.update("INSERT INTO categories(name,level,visible,sort_order) VALUES (?,1,1,0)", categoryName);
        Long category = jdbc.queryForObject("SELECT id FROM categories WHERE name=?", Long.class, categoryName);
        String productName = "物流商品-" + UUID.randomUUID();
        jdbc.update("INSERT INTO products(shop_id,category_id,name,status) VALUES (?,?,?,'ON_SALE')",
                shop.getId(), category, productName);
        Long product = jdbc.queryForObject("SELECT id FROM products WHERE name=?", Long.class, productName);
        jdbc.update("INSERT INTO skus(product_id,option_signature,price,stock) VALUES (?,?,40,1)",
                product, UUID.randomUUID().toString().replace("-", "").repeat(2));
        Long sku = jdbc.queryForObject("SELECT id FROM skus WHERE product_id=?", Long.class, product);
        orders.insertCheckoutItem(order.getId(), sku, productName, "标准版", 1, new BigDecimal("40.00"));
        return order;
    }

    private MockHttpSession session(Long userId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("userId", userId);
        return session;
    }
}
