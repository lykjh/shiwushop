package com.shiwushop.product.cache;

import com.shiwushop.common.BusinessException;
import com.shiwushop.product.dto.product.PublicProductQuery;
import com.shiwushop.product.vo.product.PublicProductPageVO;
import com.shiwushop.product.service.PublicProductService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.dao.DataAccessException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class PublicProductCache {
    // Redis Cluster 的多键脚本要求两个键落在同一槽。
    /** 无筛选首页首批商品的缓存键；与回源锁共用 {home} 槽位。 */
    private static final String HOME_KEY = "shiwushop:public:products:v3:{home}:page";
    /** 首页缓存回源租约键；与首页数据键共用 {home} 槽位。 */
    private static final String LOCK_KEY = "shiwushop:public:products:v3:{home}:lock";
    // 只释放自己持有的租约，避免过期后的旧请求删掉新请求的租约。
    private static final DefaultRedisScript<Long> RELEASE_LOCK = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end; return 0",
            Long.class);
    // 回填也核对租约，防止慢查询在租约过期后覆盖较新的首页数据。
    private static final DefaultRedisScript<Long> FILL_IF_OWNER = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end; " +
                    "redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3]); return 1",
            Long.class);
    /** 查询公开商品的服务。缓存未命中需要回源时，或请求不符合缓存条件时，由它读取商品数据。 */
    private final PublicProductService products;
    /** 读写 Redis 首页缓存，获取和释放回源锁，并执行校验锁归属的回填脚本。 */
    private final StringRedisTemplate redis;
    /** 把首页商品列表序列化为 Redis 中的 JSON，并将命中的 JSON 还原为列表对象。 */
    private final ObjectMapper json;
    /** 本应用实例的兜底回源许可。Redis 故障或等待回填超时后，同一时刻只允许一个兜底请求查库。 */
    private final Semaphore fallbackSlot = new Semaphore(1);

    /** 首页缓存回填后的有效期，单位为秒，默认 5 秒。 */
    @Value("${shop.public-cache.ttl-seconds:5}")
    private long ttlSeconds;
    /** Redis 回源锁的租约时长，单位为秒，默认 30 秒。到期后其他请求可以重新获取锁。 */
    @Value("${shop.public-cache.lock-seconds:30}")
    private long lockSeconds;
    /** 等待缓存回填和等待本地兜底许可的时间，单位为毫秒，默认每段各 1000 毫秒。 */
    @Value("${shop.public-cache.wait-millis:1000}")
    private long waitMillis;

    /**
     * 只缓存无筛选的首页首批；其他筛选和深页直接查公开商品服务。
     * 缓存未命中时用 Redis 租约限制同键回源，等待者短暂重读；超时或缓存故障进入有界兜底。
     */
    public PublicProductPageVO list(PublicProductQuery query) {
        if (query.afterId() != null || query.size() != 20 || query.categoryId() != null
                || query.brandId() != null || query.shopId() != null
                || query.minPrice() != null || query.maxPrice() != null) {
            return products.publicList(query);
        }
        String token;
        boolean acquired;
        try {
            PublicProductPageVO cached = readHome();
            if (cached != null)
                return cached;
            token = UUID.randomUUID().toString();
            acquired = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LOCK_KEY, token,
                    Duration.ofSeconds(lockSeconds)));
        } catch (DataAccessException | JacksonException e) {
            log.warn("公开商品缓存读取失败：{}", e.getClass().getSimpleName());
            return fallback(query);
        }
        return acquired ? loadWithLease(query, token) : waitForPage(query);
    }

    private PublicProductPageVO loadWithLease(PublicProductQuery query, String token) {
        try {
            PublicProductPageVO cached = readHomeOrMiss();
            if (cached != null)
                return cached;
            PublicProductPageVO result = products.publicList(query);
            fillIfOwner(token, result);
            return result;
        } finally {
            try {
                redis.execute(RELEASE_LOCK, List.of(LOCK_KEY), token);
            } catch (DataAccessException e) {
                log.warn("公开商品回源租约释放失败：{}", e.getClass().getSimpleName());
            }
        }
    }

    private void fillIfOwner(String token, PublicProductPageVO result) {
        try {
            redis.execute(FILL_IF_OWNER, List.of(HOME_KEY, LOCK_KEY), token,
                    json.writeValueAsString(result), Long.toString(TimeUnit.SECONDS.toMillis(ttlSeconds)));
        } catch (DataAccessException | JacksonException e) {
            log.warn("公开商品缓存写入失败：{}", e.getClass().getSimpleName());
        }
    }

    private PublicProductPageVO waitForPage(PublicProductQuery query) {
        try {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis);
            while (System.nanoTime() < deadline) {
                Thread.sleep(ThreadLocalRandom.current().nextLong(20, 51));
                PublicProductPageVO cached = readHome();
                if (cached != null)
                    return cached;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "商品列表暂不可用", e);
        } catch (DataAccessException | JacksonException e) {
            log.warn("公开商品缓存读取失败：{}", e.getClass().getSimpleName());
        }
        return fallback(query);
    }

    /**
     * Redis 故障或等待回填超时后的兜底入口。每个应用实例最多一个回源查询；
     * 未在等待期限内取得许可时再查一次缓存，仍未命中则返回 503。
     */
    private PublicProductPageVO fallback(PublicProductQuery query) {
        boolean acquired;
        try {
            acquired = fallbackSlot.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "商品列表暂不可用", e);
        }

        try {
            PublicProductPageVO cached = readHomeOrMiss();
            if (cached != null)
                return cached;
            if (!acquired)
                throw new BusinessException(503, "商品列表暂不可用");
            return products.publicList(query);
        } finally {
            if (acquired)
                fallbackSlot.release();
        }
    }

    /** 已进入回源流程时，缓存读取故障按未命中处理，查库仍受调用方的锁或许可保护。 */
    private PublicProductPageVO readHomeOrMiss() {
        try {
            return readHome();
        } catch (DataAccessException | JacksonException e) {
            log.warn("公开商品缓存读取失败：{}", e.getClass().getSimpleName());
            return null;
        }
    }

    /** 读取并反序列化首页缓存；键不存在时返回空，由调用方决定回源或等待。 */
    private PublicProductPageVO readHome() {
        String value = redis.opsForValue().get(HOME_KEY);
        return value == null ? null : json.readValue(value, PublicProductPageVO.class);
    }
}
