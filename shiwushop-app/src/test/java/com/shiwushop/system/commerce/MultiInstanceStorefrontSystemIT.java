package com.shiwushop.system.commerce;

import com.shiwushop.support.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 两个进程共用会话、搜索配置和持久文件，按一次浏览器请求切换节点。 */
class MultiInstanceStorefrontSystemIT {
    private final String primary = SystemEnvironment.base();
    private final String peer = SystemEnvironment.peer();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void logoutOnPeerRevokesTheOriginalSession() throws Exception {
        try (var accounts = new TestAccounts(SystemEnvironment.database());
             var owner = CommerceFixture.login(primary, accounts.create("USER", "Shop123!"));
             var raw = HttpClient.newHttpClient()) {
            var me = HttpRequest.newBuilder(URI.create(peer + "/users/me")).timeout(Duration.ofSeconds(10))
                    .header("Cookie", owner.cookieHeader("/users/me")).GET().build();
            assertEquals(200, raw.send(me, HttpResponse.BodyHandlers.ofString()).statusCode());
            var logout = HttpRequest.newBuilder(URI.create(peer + "/users/logout")).timeout(Duration.ofSeconds(10))
                    .header("Cookie", owner.cookieHeader("/users/logout"))
                    .header("X-CSRF-TOKEN", owner.csrfToken())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            assertEquals(200, raw.send(logout, HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(401, owner.get("/users/me").statusCode());
            assertEquals(401, raw.send(me, HttpResponse.BodyHandlers.ofString()).statusCode());
        }
    }

    @Test
    void searchCursorContinuesOnPeerOnlyForTheSameQuery() throws Exception {
        try (var shop = new CatalogFixture(SystemEnvironment.database());
             var a = new HttpAccountClient(primary); var b = new HttpAccountClient(peer)) {
            long exact = shop.product("SAMLA", "ON_SALE", "19.90", 3);
            long model = shop.product("宜家SAMLA储物盒 22L", "ON_SALE", "29.90", 2);
            String path = "/discovery/products?shopId=" + shop.shop + "&size=1&q=";
            var first = a.get(path + "samla");
            assertEquals(200, first.statusCode(), first.body());
            var page = json.readTree(first.body()).path("data");
            assertEquals(exact, page.path("items").get(0).path("id").asLong());
            assertTrue(page.path("hasMore").asBoolean());
            String cursor = "&cursor=" + page.path("nextCursor").asString();
            var next = b.get(path + "samla" + cursor);
            assertEquals(200, next.statusCode(), next.body());
            var end = json.readTree(next.body()).path("data");
            assertEquals(model, end.path("items").get(0).path("id").asLong());
            assertFalse(end.path("hasMore").asBoolean());
            assertEquals(400, b.get(path + "billy" + cursor).statusCode());
        }
    }

    @Test
    void peerReadsTheSameImageOnlyAfterPublication() throws Exception {
        var jdbc = SystemEnvironment.database();
        var root = testRoot("system.media-root");
        try (var shop = new CatalogFixture(jdbc); var merchant = CommerceFixture.login(primary, shop.merchant);
             var browser = HttpClient.newHttpClient()) {
            var image = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "png", image);
            var upload = merchant.upload("/media", image.toByteArray(), "收纳箱.png", "image/png");
            assertEquals(200, upload.statusCode(), upload.body());
            long media = json.readTree(upload.body()).path("data").path("id").asLong();
            shop.trackMedia(media, root);
            String path = "/media/" + media;
            var request = HttpRequest.newBuilder(URI.create(peer + path)).timeout(Duration.ofSeconds(10)).GET().build();
            assertEquals(404, browser.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
            long product = shop.product("透明收纳箱", "ON_SALE", "29.90", 3);
            jdbc.update("INSERT INTO product_images(product_id,media_id,sort_order,is_cover) VALUES(?,?,0,1)",
                    product, media);
            var fromA = browser.send(HttpRequest.newBuilder(URI.create(primary + path))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            var fromB = browser.send(request, HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, fromA.statusCode());
            assertEquals(200, fromB.statusCode());
            assertTrue(fromA.body().length > 0);
            assertArrayEquals(fromA.body(), fromB.body());
        }
    }

    @Test
    void samePrivateBillOnBothNodesRequiresAdministratorAndMatchingDigest() throws Exception {
        var jdbc = SystemEnvironment.database();
        var root = testRoot("system.bill-root");
        assertNotEquals(root, testRoot("system.media-root"));
        Files.createDirectories(root);
        String key = UUID.randomUUID().toString();
        Path file = root.resolve(key);
        byte[] data = "PK-isolated-test-bill".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        try (var accounts = new TestAccounts(jdbc)) {
            var admin = accounts.create("ADMIN", "Shop123!");
            Files.write(file, data, java.nio.file.StandardOpenOption.CREATE_NEW);
            try {
                jdbc.update("""
                        INSERT INTO payment_bills(channel,app_id,seller_id,bill_type,bill_date,sha256,
                            byte_size,storage_key,status,downloaded_by,downloaded_at)
                        VALUES('ALIPAY_SANDBOX',?,'merchant','trade',CURRENT_DATE,?,?,?,
                            'DOWNLOADED_UNPARSED',?,NOW())
                        """, key, hash, data.length, key, admin.id());
                long id = Objects.requireNonNull(jdbc.queryForObject(
                        "SELECT id FROM payment_bills WHERE storage_key=?", Long.class, key));
                String path = "/admin/payment-bills/" + id + "/file";
                checkPrivateBill(accounts, admin, file, data, path);
            } finally {
                Files.deleteIfExists(file);
                jdbc.update("DELETE FROM payment_bills WHERE storage_key=?", key);
            }
        }
    }

    private void checkPrivateBill(TestAccounts accounts, TestAccounts.Account admin, Path file, byte[] data,
                                  String path) throws Exception {
        try (var a = CommerceFixture.login(primary, admin);
             var b = CommerceFixture.login(peer, admin);
             var buyer = CommerceFixture.login(peer, accounts.create("USER", "Shop123!"))) {
            assertEquals(403, buyer.get(path).statusCode());
            assertEquals("PK-isolated-test-bill", a.get(path).body());
            assertEquals("PK-isolated-test-bill", b.get(path).body());
            data[2] ^= 1;
            Files.write(file, data);
            assertEquals(503, b.get(path).statusCode());
        }
    }

    private Path testRoot(String property) {
        Path root = Path.of(Objects.requireNonNull(System.getProperty(property))).toAbsolutePath().normalize();
        assertTrue(root.startsWith(Path.of("target").toAbsolutePath().normalize()));
        return root;
    }
}
