package com.shiwushop.integration.component.shop;

import com.shiwushop.support.TestRegistration;
import com.shiwushop.support.CommerceFixture;
import com.shiwushop.support.HttpAccountClient;
import com.shiwushop.support.TestAccounts;

import com.shiwushop.user.dto.user.RegisterDTO;
import com.shiwushop.merchant.entity.shop.Shop;
import com.shiwushop.merchant.mapper.shop.ShopMapper;
import com.shiwushop.user.service.RegisterService;
import org.junit.jupiter.api.Test;
import com.shiwushop.common.captcha.CaptchaProofStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.Map;

import static com.shiwushop.support.MockLogin.withMockLogin;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class MerchantShopListTests {
    @LocalServerPort
    private int port;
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

    @Test
    @Transactional
    void listsOnlyOwnShopsIncludingPausedOnes() throws Exception {
        Long owner = user("MERCHANT");
        Shop open = shop(owner, 1);
        Shop paused = shop(owner, 0);
        Shop foreign = shop(user("MERCHANT"), 1);

        mockMvc.perform(get("/merchant/shops").with(withMockLogin(session(owner))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == " + open.getId() + ")].enabled").value(hasItem(1)))
                .andExpect(jsonPath("$.data[?(@.id == " + paused.getId() + ")].enabled").value(hasItem(0)))
                .andExpect(jsonPath("$.data[*].id").value(not(hasItem(foreign.getId().intValue()))));
    }

    @Test
    void requiresMerchantLogin() throws Exception {
        String base = "http://127.0.0.1:" + port;
        String shops = "/merchant/shops";
        try (var accounts = new TestAccounts(jdbcTemplate); var anonymous = new HttpAccountClient(base)) {
            var merchant = accounts.create("MERCHANT", "Shop123!");
            var admin = accounts.create("ADMIN", "Shop123!");
            var buyer = accounts.create("USER", "Shop123!");
            try (var merchantClient = CommerceFixture.login(base, merchant);
                 var adminClient = CommerceFixture.login(base, admin);
                 var buyerClient = CommerceFixture.login(base, buyer)) {
                assertEquals(401, anonymous.get(shops).statusCode());
                assertEquals(403, buyerClient.get(shops).statusCode());
                String jwt = merchantClient.authToken();
                assertEquals(200, merchantClient.replayAuthToken(shops, jwt).statusCode());
                var disabled = adminClient.request("PUT", "/admin/users/" + merchant.id() + "/status",
                        Map.of("status", "DISABLED", "reason", "merchant login test"));
                assertEquals(200, disabled.statusCode(), disabled.body());
                assertEquals(401, merchantClient.replayAuthToken(shops, jwt).statusCode());
            } finally {
                jdbcTemplate.update("DELETE FROM account_action_items WHERE target_user_id=?", merchant.id());
                jdbcTemplate.update("DELETE FROM audit_events WHERE target_type='USER_ACCOUNT' AND target_id=?",
                        merchant.id());
            }
        }
    }

    private Long user(String role) {
        String username = "shop_list_" + UUID.randomUUID().toString().replace("-", "");
        TestRegistration.register(userService, registrationProofs, new RegisterDTO(username, "Shop123!", null));
        jdbcTemplate.update("UPDATE user_accounts SET role = ? WHERE username = ?", role, username);
        return jdbcTemplate.queryForObject(
                "SELECT user_id FROM user_accounts WHERE username = ?", Long.class, username);
    }

    private Shop shop(Long owner, int enabled) {
        Shop shop = new Shop();
        shop.setOwnerUserId(owner);
        shop.setName("店铺-" + UUID.randomUUID());
        shop.setEnabled(enabled);
        shopMapper.insert(shop);
        return shop;
    }

    private MockHttpSession session(Long userId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("userId", userId);
        return session;
    }
}
