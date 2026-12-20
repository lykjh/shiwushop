package com.shiwushop.system.account;

import com.shiwushop.support.HttpAccountClient;
import com.shiwushop.support.SystemEnvironment;
import com.shiwushop.support.TestAccounts;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 对独立进程进行系统验证；显式指定 system.base-url 才可运行，无内嵌 Spring 容器。 */
class AccountSessionSystemIT {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void loginMeChangePasswordAndLogoutAcrossRealRequests() throws Exception {
        try (var fixtures = new TestAccounts(SystemEnvironment.database());
             var client = new HttpAccountClient(SystemEnvironment.base())) {
            var account = fixtures.create("USER", "Shop123!");
            String username = account.username();
            client.csrf();
            String anonymous = client.browserId();
            var login = client.post("/users/login", Map.of("username", username, "password", "Shop123!"));
            assertEquals(200, login.statusCode(), login.body());
            assertNotEquals(anonymous, client.browserId());
            assertTrue(login.headers().allValues("Set-Cookie").stream()
                    .noneMatch(cookie -> cookie.startsWith("MALLFLOW=") || cookie.startsWith("JSESSIONID=")));
            var me = client.get("/users/me");
            assertEquals(200, me.statusCode());
            assertEquals(account.id(), json.readTree(me.body()).path("data").path("id").asLong());
            client.csrf();
            var change = client.post("/users/password", Map.of("oldPassword", "Shop123!", "newPassword", "Shop456!"));
            assertEquals(200, change.statusCode(), change.body());
            assertEquals(401, client.get("/users/me").statusCode());
            client.csrf();
            assertEquals(401,
                    client.post("/users/login", Map.of("username", username, "password", "Shop123!")).statusCode());
            var relogin = client.post("/users/login", Map.of("username", username, "password", "Shop456!"));
            assertEquals(200, relogin.statusCode(), relogin.body());
            client.csrf();
            String priorLogout = client.browserId();
            assertEquals(200, client.post("/users/logout", Map.of()).statusCode());
            assertNotEquals(priorLogout, client.browserId());
            assertEquals(401, client.get("/users/me").statusCode());
        }
    }
}
