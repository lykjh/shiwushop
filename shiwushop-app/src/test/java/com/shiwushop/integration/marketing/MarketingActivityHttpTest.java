package com.shiwushop.integration.marketing;

import com.shiwushop.support.CommerceFixture;
import com.shiwushop.support.HttpAccountClient;
import com.shiwushop.support.TestAccounts;
import com.shiwushop.marketing.dto.ActivityDecision;
import com.shiwushop.marketing.dto.ActivityDraft;
import com.shiwushop.marketing.service.MarketingActivityService;
import com.shiwushop.marketing.vo.ActivityAdminVO;
import com.shiwushop.marketing.mapper.MarketingActivityMapper;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.autoconfigure.exclude=", "shop.marketing.enabled=true", "shop.member.enabled=false",
        "spring.datasource.hikari.maximum-pool-size=12",
        "shop.privacy.key-v1-base64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MarketingActivityHttpTest {
    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    MarketingActivityService activities;
    @Autowired
    PlatformTransactionManager transactions;
    @MockitoSpyBean
    MarketingActivityMapper mapper;
    CommerceFixture fixture;
    HttpAccountClient adminClient, reviewerClient;
    TestAccounts.Account admin, reviewer;
    final ObjectMapper json = new ObjectMapper();
    String merchantRoot;

    @BeforeEach
    void prepare() throws Exception {
        try (var c = jdbc.getDataSource().getConnection()) {
            assertTrue(c.getMetaData().getURL().startsWith("jdbc:mysql://127.0.0.1:24306/shiwushop_marketing_"));
        }
        String base = "http://127.0.0.1:" + port;
        fixture = new CommerceFixture(jdbc, base);
        admin = new TestAccounts(jdbc).create("ADMIN", "Shop123!");
        adminClient = CommerceFixture.login(base, admin);
        reviewer = new TestAccounts(jdbc).create("ADMIN", "Shop123!");
        reviewerClient = CommerceFixture.login(base, reviewer);
        merchantRoot = "/merchant/shops/" + fixture.catalog.shop + "/marketing";
    }

    @AfterEach
    void close() {
        if (adminClient != null)
            adminClient.close();
        if (reviewerClient != null)
            reviewerClient.close();
        if (fixture != null) {
            fixture.client.close();
            fixture.merchantClient.close();
        }
    }

    Map<String, Object> draft() {
        var body = new LinkedHashMap<String, Object>();
        body.put("name", "冬日活动");
        body.put("type", "LIMITED_PRICE");
        body.put("startAt", "2035-11-01T00:00:00+08:00");
        body.put("endAt", "2035-12-01T00:00:00+08:00");
        body.put("eligibleLevelCodes", List.of("ORDINARY", "SILVER"));
        body.put("rulesText", "指定商品优惠");
        body.put("scopes", List.of(Map.of("skuId", fixture.sku, "scopeRole", "SALE", "activityPrice", 10)));
        body.put("tiers", List.of());
        body.put("couponRule", null);
        body.put("budgetProposals",
                List.of(Map.of("party", "MERCHANT", "shopId", fixture.catalog.shop, "budgetAmount", 100,
                        "platformShareBp", 0)));
        return body;
    }

    HttpResponse<String> create(Map<String, Object> body, String key) throws Exception {
        return adminClient.request("POST", "/admin/marketing/activities", body, true, Map.of("Idempotency-Key", key));
    }

    long id(HttpResponse<String> response) {
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body()).path("data").path("id").asLong();
    }

    String etag(HttpResponse<String> response) {
        return response.headers().firstValue("ETag").orElseThrow();
    }

    String latest(long id) throws Exception {
        return etag(adminClient.get("/admin/marketing/activities/" + id));
    }

    HttpResponse<String> edit(long id, String tag, Map<String, Object> body) throws Exception {
        return adminClient.request("PUT", "/admin/marketing/activities/" + id, body, true, Map.of("If-Match", tag));
    }

    long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Test
    void groupDraftOnlyAcceptsTwoMembersAtCreateAndEdit() throws Exception {
        var body = draft();
        body.put("type", "GROUP");
        body.put("scopes", List.of(Map.of("skuId", fixture.sku, "scopeRole", "SALE", "activityPrice", 10,
                "teamSize", 2, "participationSeconds", 60)));
        long activity = id(create(body, "group-two-members"));
        body.put("scopes", List.of(Map.of("skuId", fixture.sku, "scopeRole", "SALE", "activityPrice", 10,
                "teamSize", 3, "participationSeconds", 60)));
        assertEquals(400, create(body, "group-three-members").statusCode());
        assertEquals(400, edit(activity, latest(activity), body).statusCode());
        assertEquals(1, count("SELECT COUNT(*) FROM marketing_activities WHERE creator_user_id=?", admin.id()));
    }

    void agree(long id) throws Exception {
        var response = fixture.merchantClient.request("PUT", merchantRoot + "/activities/" + id + "/agreement",
                Map.of("platformShareBp", 0, "merchantBudgetAmount", 100, "reason", "确认本期承担"), true,
                Map.of("If-Match", latest(id)));
        assertEquals(200, response.statusCode(), response.body());
    }

    @Test
    void pagesMatchDetailsWithoutLockingActivitiesOrReadingPerRow() throws Exception {
        long shop = fixture.catalog.shop;
        long merchant = fixture.catalog.merchant.id();
        var expected = new ArrayList<ActivityAdminVO>();
        for (int i = 0; i < 21; i++) {
            var body = draft();
            if (i == 18 || i == 19) {
                body.put("scopes", List.of(Map.of("skuId", fixture.sku, "scopeRole", "SALE")));
                body.put("budgetProposals", List.of(Map.of("party", "PLATFORM", "budgetAmount", 100),
                        Map.of("party", "MERCHANT", "shopId", shop, "budgetAmount", 100, "platformShareBp", 5000)));
            }
            if (i == 18) {
                body.put("type", "FULL_REDUCTION");
                body.put("tiers", List.of(Map.of("thresholdAmount", 15, "reductionAmount", 3),
                        Map.of("thresholdAmount", 30, "reductionAmount", 8)));
            }
            if (i == 19) {
                body.put("type", "COUPON");
                body.put("couponRule", Map.of("faceAmount", 5, "thresholdAmount", 15, "issueLimit", 10,
                        "perUserLimit", 1, "claimEndAt", "2035-12-01T00:00:00+08:00", "validityDays", 30,
                        "grantMode", "CLAIM"));
            }
            long activity = id(create(body, "page-" + i));
            if (i == 20)
                agree(activity);
            expected.addFirst(activities.detail(merchant, shop, activity).activity());
        }
        var tx = new TransactionTemplate(transactions);
        int reads = tx.execute(status -> {
            long before = selectCount();
            var page = activities.list(merchant, shop, null, 20, null, null, null);
            int total = (int) (selectCount() - before);
            assertEquals(expected.subList(0, 20), page.items());
            assertTrue(page.hasMore());
            assertEquals(expected.get(19).id(), page.nextCursor());
            return total;
        });
        System.out.printf("SQL marketing page 20 activities=%d%n", reads);
        assertTrue(reads > 0 && reads <= 8, "商家 20 条活动 SELECT 次数 " + reads);
        var last = activities.list(merchant, shop, expected.get(19).id(), 20, null, null, null);
        assertEquals(List.of(expected.getLast()), last.items());
        assertFalse(last.hasMore());
        assertNull(last.nextCursor());
        assertTrue(activities.list(merchant, shop, expected.getLast().id(), 20, null, null, null).items().isEmpty());

        // 模拟编辑者持有未提交的活动锁。另一个连接应立即看到完整的旧版本。
        var newest = expected.getFirst();
        try (var connection = jdbc.getDataSource().getConnection();
             var statement = connection.prepareStatement("UPDATE marketing_activities SET name=? WHERE id=?")) {
            connection.setAutoCommit(false);
            statement.setString(1, "未提交的活动名称");
            statement.setLong(2, newest.id());
            assertEquals(1, statement.executeUpdate());
            try (var executor = Executors.newSingleThreadExecutor()) {
                try {
                    var read = executor.submit(() -> activities.list(admin.id(), null, null, 1,
                            null, null, newest.activityCode()));
                    assertEquals(List.of(newest), read.get(4, TimeUnit.SECONDS).items());
                } finally {
                    connection.rollback();
                }
            }
        }
    }

    private long selectCount() {
        return jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (rs, row) -> rs.getLong(2));
    }

    @Test
    void creationAndApprovalKeepDistinctMemberPricesWithBoundedDatabaseWork() throws Exception {
        var one = memberActivity(1);
        var hundred = memberActivity(100);
        System.out.printf("SQL marketing 1/100 SKUs create=%d/%d approve=%d/%d%n",
                one.create(), hundred.create(), one.approve(), hundred.approve());
        assertAll(
                () -> assertTrue(one.create() > 0 && hundred.create() <= one.create() + 2, hundred.toString()),
                () -> assertTrue(one.approve() > 0 && hundred.approve() <= one.approve() + 2, hundred.toString()));
    }

    private record Work(long id, int create, int approve) {}

    private Work memberActivity(int size) throws Exception {
        var body = draft();
        body.put("type", "MEMBER_PRICE");
        var scopes = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < size; i++) {
            long product = fixture.catalog.product("云南小粒咖啡 " + (250 + i) + "g", "ON_SALE", "129.90", 20);
            scopes.add(Map.of("skuId", fixture.catalog.sku(product), "scopeRole", "SALE",
                    "memberPrices", Map.of("SILVER", 20 + i, "GOLD", 18 + i, "PLATINUM", 16 + i)));
        }
        body.put("scopes", scopes.reversed());
        var draft = json.convertValue(body, ActivityDraft.class);
        var tx = new TransactionTemplate(transactions);
        var created = tx.execute(status -> {
            int before = statements();
            long id = activities.create(admin.id(), null, "member-" + size, draft).activity().id();
            return new Work(id, statements() - before, 0);
        });
        long id = created.id();
        agree(id);
        var submit = adminClient.request("POST", "/admin/marketing/activities/" + id + "/submit", null,
                true, Map.of("If-Match", latest(id)));
        assertEquals(200, submit.statusCode(), submit.body());
        return tx.execute(status -> {
            int before = statements();
            var approved = activities.decide(reviewer.id(), id, etag(submit), new ActivityDecision("APPROVE", "核对通过"));
            int queries = statements() - before;
            assertEquals("APPROVED", approved.activity().status());
            assertEquals(size, approved.activity().scopes().size());
            for (int i = 0; i < size; i++) {
                var expected = draft.scopes().get(i);
                var saved = approved.activity().scopes().get(i).draft();
                assertEquals(expected.skuId(), saved.skuId());
                assertEquals(0, expected.memberPrices().silver().compareTo(saved.memberPrices().silver()));
                assertEquals(0, expected.memberPrices().gold().compareTo(saved.memberPrices().gold()));
                assertEquals(0, expected.memberPrices().platinum().compareTo(saved.memberPrices().platinum()));
            }
            return new Work(id, created.create(), queries);
        });
    }

    private int statements() {
        return jdbc.queryForList("""
                SHOW SESSION STATUS WHERE Variable_name IN ('Com_select','Com_insert','Com_update','Com_update_multi')
                """).stream().mapToInt(row -> Integer.parseInt(row.get("Value").toString())).sum();
    }

    @Test
    void giftTiersKeepTheirGiftRowAcrossAnEditWhenSaleAndGiftShareASku() throws Exception {
        long first = fixture.sku;
        long other = fixture.catalog.sku(fixture.catalog.product("手冲滤纸", "ON_SALE", "12.90", 10));
        var sale = Map.of("skuId", first, "scopeRole", "SALE");
        var gift = Map.of("skuId", first, "scopeRole", "GIFT", "unitCostAmount", 8);
        var paper = Map.of("skuId", other, "scopeRole", "GIFT", "unitCostAmount", 3);
        var body = draft();
        body.put("type", "FULL_GIFT");
        body.put("scopes", List.of(sale, paper, gift));
        body.put("tiers", List.of(
                Map.of("thresholdAmount", 20, "giftSkuId", other, "giftQuantity", 1),
                Map.of("thresholdAmount", 40, "giftSkuId", first, "giftQuantity", 2)));
        long id = id(create(body, "two-gifts"));
        for (var order : List.of(List.of(paper, gift, sale), List.of(sale, gift, paper))) {
            var current = activities.detail(admin.id(), null, id);
            var tiers = current.activity().tiers();
            assertEquals(List.of(other, first), tiers.stream().map(t -> t.giftSkuId()).toList());
            assertEquals(List.of(1, 2), tiers.stream().map(t -> t.giftQuantity()).toList());
            assertEquals(2, count("""
                    SELECT COUNT(*) FROM marketing_threshold_tiers t
                    JOIN marketing_activity_skus s ON s.id=t.gift_activity_sku_id
                    WHERE t.activity_id=? AND s.activity_id=t.activity_id AND s.scope_role='GIFT'
                    """, id));
            body.put("scopes", order);
            activities.edit(admin.id(), null, id, current.etag(), json.convertValue(body, ActivityDraft.class));
        }
    }

    @Test
    void createReplayEditAndAgreementUsePersistentContentVersion() throws Exception {
        var body = draft();
        var first = create(body, "draft:~1");
        long activity = id(first);
        assertEquals(activity, id(create(body, "draft:~1")));
        assertEquals(1, count("SELECT COUNT(*) FROM marketing_activities WHERE creator_user_id=?", admin.id()));
        agree(activity);
        assertTrue(json.readTree(adminClient.get("/admin/marketing/activities/" + activity).body()).path("data")
                .path("agreementsComplete").asBoolean());
        var old = latest(activity);
        body.put("name", "编辑名称");
        var edited = edit(activity, old, body);
        assertEquals(200, edited.statusCode(), edited.body());
        assertFalse(json.readTree(edited.body()).path("data").path("agreementsComplete").asBoolean());
        assertEquals(409, edit(activity, old, body).statusCode());
        assertEquals(409, create(body, "draft:~1").statusCode());
        assertEquals(activity, id(create(draft(), "draft:~1")));
        assertEquals("编辑名称",
                json.readTree(create(draft(), "draft:~1").body()).path("data").path("name").asString());
        assertEquals(403, fixture.merchantClient.request("PUT", merchantRoot + "/activities/" + activity, body, true,
                Map.of("If-Match", latest(activity))).statusCode());
    }

    @Test
    void ledgerBudgetCannotBeDeletedOrRepricedAndItsIdSurvivesDraftEdit() throws Exception {
        var body = draft();
        var proposals = new ArrayList<Map<String, Object>>();
        proposals.add(Map.of("party", "PLATFORM", "budgetAmount", 50));
        proposals.add(
                Map.of("party", "MERCHANT", "shopId", fixture.catalog.shop, "budgetAmount", 100, "platformShareBp", 0));
        body.put("budgetProposals", proposals);
        long activity = id(create(body, "ledger-budget"));
        long budget = count("SELECT id FROM marketing_budgets WHERE activity_id=? AND party='PLATFORM'", activity);
        var adjusted = adminClient.request("POST", "/admin/marketing/budgets/" + budget + "/adjustments",
                Map.of("deltaAmount", 10, "reason", "追加额度", "evidenceRef", "批准单"), true,
                Map.of("Idempotency-Key", "add:10"));
        assertEquals(200, adjusted.statusCode(), adjusted.body());
        String tag = latest(activity);
        body.put("budgetProposals", List.of(proposals.get(1)));
        assertEquals(409, edit(activity, tag, body).statusCode());
        body.put("budgetProposals", proposals);
        assertEquals(409, edit(activity, tag, body).statusCode());
        proposals.set(0, Map.of("party", "PLATFORM", "budgetAmount", 60));
        body.put("name", "保持原账本");
        var edited = edit(activity, tag, body);
        assertEquals(200, edited.statusCode(), edited.body());
        assertEquals(budget,
                count("SELECT id FROM marketing_budgets WHERE activity_id=? AND party='PLATFORM'", activity));
        assertEquals(1, count("SELECT COUNT(*) FROM marketing_budget_entries WHERE budget_id=?", budget));
        assertEquals(60, count("SELECT budget_amount FROM marketing_budgets WHERE id=?", budget));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_events WHERE target_id=? AND action='ACTIVITY_DRAFT_EDITED'",
                activity));
    }

    @Test
    void submitRequiresAgreementAndDifferentReviewerAndApprovalFreezesDraft() throws Exception {
        long activity = id(create(draft(), "approval"));
        String path = "/admin/marketing/activities/" + activity;
        assertEquals(409,
                adminClient.request("POST", path + "/submit", null, true, Map.of("If-Match", latest(activity)))
                        .statusCode());
        agree(activity);
        var submitted = adminClient.request("POST", path + "/submit", null, true, Map.of("If-Match", latest(activity)));
        assertEquals(200, submitted.statusCode(), submitted.body());
        var decision = Map.of("decision", "APPROVE", "reason", "核对通过");
        assertEquals(403,
                adminClient.request("POST", path + "/decision", decision, true, Map.of("If-Match", etag(submitted)))
                        .statusCode());
        var approved = reviewerClient.request("POST", path + "/decision", decision, true,
                Map.of("If-Match", etag(submitted)));
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", json.readTree(approved.body()).path("data").path("status").asString());
        assertEquals(409, edit(activity, etag(approved), draft()).statusCode());
    }

    @Test
    void concurrentCreationWithOneKeyWritesOneWholeActivity() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var gate = new CyclicBarrier(6);
            var futures = new ArrayList<Future<Long>>();
            for (int i = 0; i < 6; i++)
                futures.add(executor.submit(() -> {
                    gate.await();
                    return id(create(draft(), "same-key"));
                }));
            var ids = new HashSet<Long>();
            for (var f : futures)
                ids.add(f.get(30, TimeUnit.SECONDS));
            assertEquals(1, ids.size());
            long activity = ids.iterator().next();
            assertEquals(1, count("SELECT COUNT(*) FROM marketing_activity_skus WHERE activity_id=?", activity));
            assertEquals(1, count("SELECT COUNT(*) FROM audit_events WHERE target_id=? AND action='ACTIVITY_CREATED'",
                    activity));
        }
    }

    long pending(String key) throws Exception {
        long activity = id(create(draft(), key));
        agree(activity);
        var submitted = adminClient.request("POST", "/admin/marketing/activities/" + activity + "/submit", null, true,
                Map.of("If-Match", latest(activity)));
        assertEquals(200, submitted.statusCode(), submitted.body());
        return activity;
    }

    HttpResponse<String> approve(long activity, String tag) throws Exception {
        return reviewerClient.request("POST", "/admin/marketing/activities/" + activity + "/decision",
                Map.of("decision", "APPROVE", "reason", "核对通过"), true, Map.of("If-Match", tag));
    }

    @Test
    void overlappingApprovalsAreSerializedAtTheSku() throws Exception {
        long first = pending("overlap-a"), second = pending("overlap-b");
        String aTag = latest(first), bTag = latest(second);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var gate = new CyclicBarrier(2);
            var a = executor.submit(() -> {
                gate.await();
                return approve(first, aTag);
            });
            var b = executor.submit(() -> {
                gate.await();
                return approve(second, bTag);
            });
            var responses = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
            assertEquals(List.of(200, 409), responses.stream().map(HttpResponse::statusCode).sorted().toList(),
                    responses.toString());
        }
    }

    @Test
    void stateReplayVersionAndTimerPreserveOriginalDecision() throws Exception {
        long activity = pending("state");
        String path = "/admin/marketing/activities/" + activity;
        String pendingTag = latest(activity);
        assertEquals(200, approve(activity, pendingTag).statusCode());
        assertEquals(200, approve(activity, pendingTag).statusCode());
        assertEquals(1,
                count("SELECT COUNT(*) FROM audit_events WHERE target_id=? AND action='ACTIVITY_APPROVED_FROM_PENDING_REVIEW'",
                        activity));
        var reason = Map.of("reason", "下一期价格");
        var version = adminClient.request("POST", path + "/versions", reason, true, Map.of("Idempotency-Key", "v:2"));
        long next = id(version);
        assertNotEquals(activity, next);
        assertEquals(2, json.readTree(version.body()).path("data").path("versionNo").asInt());
        assertFalse(json.readTree(version.body()).path("data").path("agreementsComplete").asBoolean());
        assertEquals(next,
                id(adminClient.request("POST", path + "/versions", reason, true, Map.of("Idempotency-Key", "v:2"))));
        assertEquals(409, adminClient.request("POST", path + "/versions", Map.of("reason", "不同原因"), true,
                Map.of("Idempotency-Key", "v:2")).statusCode());
        jdbc.update("UPDATE marketing_activities SET start_at='2020-01-01' WHERE id=?", activity);
        activities.advance(activity);
        activities.advance(activity);
        assertEquals("RUNNING", json.readTree(adminClient.get(path).body()).path("data").path("status").asString());
        String runningTag = latest(activity);
        var pauseReason = Map.of("reason", "核对库存");
        var paused = adminClient.request("POST", path + "/pause", pauseReason, true, Map.of("If-Match", runningTag));
        assertEquals(200, paused.statusCode(), paused.body());
        assertEquals(200,
                adminClient.request("POST", path + "/pause", pauseReason, true, Map.of("If-Match", runningTag))
                        .statusCode());
        var resumed = adminClient.request("POST", path + "/resume", Map.of("reason", "核对完成"), true,
                Map.of("If-Match", etag(paused)));
        assertEquals(200, resumed.statusCode(), resumed.body());
        doReturn(List.of()).when(mapper).due(any());
        jdbc.update("UPDATE marketing_activities SET end_at='2020-01-02' WHERE id=?", activity);
        var expired = adminClient.get(path);
        assertEquals("ENDED", json.readTree(expired.body()).path("data").path("status").asString());
        var merchantExpired = fixture.merchantClient.get(merchantRoot + "/activities/" + activity);
        assertEquals("ENDED", json.readTree(merchantExpired.body()).path("data").path("status").asString());
        var filter = "?type=LIMITED_PRICE&activityCode="
                + json.readTree(expired.body()).path("data").path("activityCode").asString();
        var ended = adminClient.get("/admin/marketing/activities" + filter + "&status=ENDED");
        assertEquals(activity, json.readTree(ended.body()).path("data").path("items").path(0).path("id").asLong());
        var running = fixture.merchantClient.get(merchantRoot + "/activities" + filter + "&status=RUNNING");
        assertEquals(200, running.statusCode(), running.body());
        assertEquals(0, json.readTree(running.body()).path("data").path("items").size());
        assertEquals(409, adminClient.request("POST", path + "/pause", pauseReason, true,
                Map.of("If-Match", etag(expired))).statusCode());
        assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM marketing_activities WHERE id=?",
                String.class, activity));
        activities.advance(activity);
        activities.advance(activity);
        assertEquals("ENDED", json.readTree(adminClient.get(path).body()).path("data").path("status").asString());
        assertEquals(etag(expired), latest(activity));
        assertEquals(1,
                count("SELECT COUNT(*) FROM audit_events WHERE target_id=? AND action='ACTIVITY_ENDED_FROM_RUNNING'",
                        activity));
    }

    @Test
    void auditFailureRollsBackAllDraftRowsAndOriginalKeyCanRetry() throws Exception {
        doThrow(new IllegalStateException("injected activity audit failure")).when(mapper)
                .audit(eq(admin.id()), anyLong(), eq("ACTIVITY_CREATED"), anyString(), any());
        var failed = create(draft(), "audit-rollback");
        assertEquals(500, failed.statusCode(), failed.body());
        assertEquals(0, count("SELECT COUNT(*) FROM marketing_activities WHERE creator_user_id=?", admin.id()));
        reset(mapper);
        long activity = id(create(draft(), "audit-rollback"));
        assertEquals(1, count("SELECT COUNT(*) FROM marketing_activity_skus WHERE activity_id=?", activity));
    }

    @Test
    void ordinaryPriceCannotUndercutApprovedMemberPriceUntilActivityIsTerminated() throws Exception {
        var body = draft();
        body.put("type", "MEMBER_PRICE");
        body.put("scopes", List.of(Map.of("skuId", fixture.sku, "scopeRole", "SALE",
                "memberPrices", Map.of("SILVER", 18, "GOLD", 16, "PLATINUM", 14))));
        long activity = id(create(body, "member-price"));
        agree(activity);
        String path = "/admin/marketing/activities/" + activity;
        assertEquals(200,
                adminClient.request("POST", path + "/submit", null, true, Map.of("If-Match", latest(activity)))
                        .statusCode());
        assertEquals(200, approve(activity, latest(activity)).statusCode());
        String skuPath = "/merchant/products/" + fixture.product + "/skus/" + fixture.sku;
        assertEquals(200, fixture.merchantClient.request("PUT", "/merchant/products/" + fixture.product
                + "/status", Map.of("status", "OFF_SALE"), true, Map.of()).statusCode());
        var blocked = fixture.merchantClient.request("PUT", skuPath, Map.of("price", 17, "stock", 20), true, Map.of());
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals(activity, json.readTree(blocked.body()).path("data").path("activityIds").get(0).asLong());
        assertEquals(new java.math.BigDecimal("19.90"),
                jdbc.queryForObject("SELECT price FROM skus WHERE id=?", java.math.BigDecimal.class, fixture.sku));
        assertEquals(200,
                fixture.merchantClient.request("PUT", skuPath, Map.of("price", 18, "stock", 20), true, Map.of())
                        .statusCode());
        var terminated = adminClient.request("POST", path + "/terminate", Map.of("reason", "重设下期会员价"), true,
                Map.of("If-Match", latest(activity)));
        assertEquals(200, terminated.statusCode(), terminated.body());
        assertEquals(200,
                fixture.merchantClient.request("PUT", skuPath, Map.of("price", 17, "stock", 20), true, Map.of())
                        .statusCode());
        assertEquals(18,
                count("SELECT p.price FROM marketing_member_prices p JOIN marketing_activity_skus s ON s.id=p.activity_sku_id WHERE s.activity_id=? AND p.level_code='SILVER'",
                        activity));
    }
}
