package com.shiwushop.integration.component.shop;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.merchant.mapper.shop.ShopMapper;
import com.shiwushop.merchant.service.impl.ShopQualificationExpiry;
import com.shiwushop.support.TestAccounts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

@SpringBootTest
class ShopQualificationExpiryTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ShopMapper shops;

    private TestAccounts accounts;
    private long owner;
    private static final Clock MIDNIGHT = Clock.fixed(Instant.parse("2099-05-09T16:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final LocalDate today = LocalDate.of(2099, 5, 10);

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(jdbc);
        owner = accounts.create("MERCHANT", "Shop123!").id();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM shops WHERE owner_user_id=?", owner);
        accounts.close();
    }

    @Test
    void completedClosuresAreIndependentOfAnOuterRollback() {
        long expired = shop("过期", today.minusDays(1));
        long valid = shop("当天", today);
        var expiry = new ShopQualificationExpiry(candidates(expired), transactions, MIDNIGHT);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            expiry.closeExpiredQualifications();
            tx.setRollbackOnly();
        });
        assertEquals(0, enabled(expired));
        assertEquals(1, enabled(valid));
    }

    @Test
    void midnightSelectionIsInclusiveOfTheLastValidDay() {
        long expiring = shop("跨日", today.minusDays(1));
        long legacy = shop("无期限", null);
        assertFalse(shops.selectExpiredQualificationIds(today.minusDays(1)).contains(expiring));
        var selected = shops.selectExpiredQualificationIds(today);
        assertTrue(selected.contains(expiring));
        assertFalse(selected.contains(legacy));
    }

    @Test
    void twoNodesWithTheSameSnapshotCloseOnceAndSkipRenewedShops() throws Exception {
        long expired = shop("过期", today.minusDays(1));
        long renewed = shop("已续期", today.minusDays(1));
        assertTrue(shops.selectExpiredQualificationIds(today).containsAll(List.of(expired, renewed)));
        var first = new ShopQualificationExpiry(candidates(expired, renewed), transactions, MIDNIGHT);
        var second = new ShopQualificationExpiry(candidates(expired, renewed), transactions, MIDNIGHT);
        jdbc.update("UPDATE shops SET qualification_valid_until=? WHERE id=?", today, renewed);

        Logger logger = (Logger) LoggerFactory.getLogger(BusinessEventLog.class);
        var events = new ListAppender<ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(first::closeExpiredQualifications);
            var two = pool.submit(second::closeExpiredQualifications);
            one.get(10, TimeUnit.SECONDS);
            two.get(10, TimeUnit.SECONDS);
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
        assertEquals(0, enabled(expired));
        assertEquals(1, enabled(renewed));
        assertEquals(1, events.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(msg -> msg.contains("action=qualification_expired entity=shop entityId=" + expired + " ")).count());
    }

    @Test
    void oneFailedUpdateDoesNotUndoOrBlockOtherClosuresAndCanBeRetried() {
        long first = shop("首家", today.minusDays(1));
        long busy = shop("繁忙", today.minusDays(1));
        long last = shop("末家", today.minusDays(1));
        ShopMapper batch = candidates(first, busy, last);
        doThrow(new TransientDataAccessResourceException("lock timeout")).when(batch).closeIfExpired(busy, today);
        new ShopQualificationExpiry(batch, transactions, MIDNIGHT).closeExpiredQualifications();
        assertEquals(0, enabled(first));
        assertEquals(1, enabled(busy));
        assertEquals(0, enabled(last));
        assertTrue(shops.selectExpiredQualificationIds(today).contains(busy));
        new ShopQualificationExpiry(candidates(busy), transactions, MIDNIGHT).closeExpiredQualifications();
        assertEquals(0, enabled(busy));
    }

    /** 冻结扫描结果，只写本用例的店铺，保留真实更新、行锁和事务。 */
    private ShopMapper candidates(Long... ids) {
        ShopMapper batch = mock(ShopMapper.class, delegatesTo(shops));
        doReturn(List.of(ids)).when(batch).selectExpiredQualificationIds(today);
        return batch;
    }

    private long shop(String name, LocalDate until) {
        jdbc.update("INSERT INTO shops(owner_user_id,name,qualification_valid_until) VALUES (?,?,?)",
                owner, name + owner, until);
        return jdbc.queryForObject("SELECT id FROM shops WHERE name=?", Long.class, name + owner);
    }

    private int enabled(long id) {
        return jdbc.queryForObject("SELECT enabled FROM shops WHERE id=?", Integer.class, id);
    }
}
