package com.shiwushop.integration.http.user;

import com.shiwushop.support.TestRegistration;
import com.shiwushop.support.HttpAccountClient;

import com.shiwushop.user.dto.user.RegisterDTO;
import com.shiwushop.user.service.RegisterService;
import org.junit.jupiter.api.Test;
import com.shiwushop.common.captcha.CaptchaProofStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.autoconfigure.exclude=",
        "spring.session.data.redis.namespace=shiwushop:session:live-test"
})
class RedisSessionLiveIT {
    @Autowired
    private CaptchaProofStore registrationProofs;
    private static final String RATE_PREFIX = "shiwushop:rate:login:test:" + UUID.randomUUID();

    @DynamicPropertySource
    static void ratePrefix(DynamicPropertyRegistry registry) {
        registry.add("shop.security.login.key-prefix", () -> RATE_PREFIX);
    }

    @Autowired
    private SessionRepository<? extends Session> repository;
    @Autowired
    private RegisterService users;
    @Autowired
    private JdbcTemplate jdbc;
    @LocalServerPort
    private int port;
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void sessionPersistsInRedisRepository() {
        verifyRepository(repository);
    }

    @Test
    void logoutRejectsOriginalJwtAndKeepsAnonymousRedisSession() throws Exception {
        String username = "redis_live_" + UUID.randomUUID().toString().replace("-", "");
        TestRegistration.register(users, registrationProofs, new RegisterDTO(username, "Shop123!", null));
        Long userId = jdbc.queryForObject("SELECT user_id FROM user_accounts WHERE username=?", Long.class, username);
        try (var client = new HttpAccountClient("http://127.0.0.1:" + port)) {
            client.csrf();
            assertEquals(200, client.post("/users/login", Map.of("username", username, "password", "Shop123!"))
                    .statusCode());
            String token = client.authToken();
            assertNotNull(token);
            String sessionId = client.sessionId();
            Session stored = repository.findById(sessionId);
            assertNotNull(stored);
            assertNull(stored.getAttribute("userId"));
            assertEquals(200, client.get("/users/me").statusCode());
            client.csrf();
            assertEquals(200, client.post("/users/logout", Map.of()).statusCode());
            assertNotNull(repository.findById(sessionId));
            assertEquals(401, client.replayAuthToken("/users/me", token).statusCode());
        } finally {
            jdbc.update("DELETE FROM user_accounts WHERE user_id=?", userId);
            jdbc.update("DELETE FROM users WHERE id=?", userId);
        }
    }

    @Test
    void repeatedLoginFailuresRequireCaptchaAcrossHttpRequests() throws Exception {
        String username = "missing_" + UUID.randomUUID().toString().replace("-", "");
        CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build()) {
            HttpResponse<String> csrfResponse = client.send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/users/csrf")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, csrfResponse.statusCode());
            String token = json.readTree(csrfResponse.body()).path("data").asString();
            URI loginUri = URI.create("http://127.0.0.1:" + port + "/users/login");
            for (int attempt = 1; attempt <= 6; attempt++) {
                HttpResponse<String> response = client.send(HttpRequest.newBuilder(loginUri)
                        .header("Content-Type", "application/json")
                        .header("X-CSRF-TOKEN", token)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"username\":\"" + username + "\",\"password\":\"wrong\"}"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertEquals(attempt <= 5 ? 401 : 403, response.statusCode());
                if (attempt == 6) {
                    assertEquals("CAPTCHA_REQUIRED",
                            json.readTree(response.body()).path("data").path("state").asString());
                }
            }
        }
    }

    private static <S extends Session> void verifyRepository(SessionRepository<S> repository) {
        S session = repository.createSession();
        session.setAttribute("anonymousFlowFixture", "ticket");
        repository.save(session);
        try {
            Session loaded = repository.findById(session.getId());
            assertNotNull(loaded);
            assertEquals("ticket", loaded.getAttribute("anonymousFlowFixture"));
        } finally {
            repository.deleteById(session.getId());
        }
    }
}
