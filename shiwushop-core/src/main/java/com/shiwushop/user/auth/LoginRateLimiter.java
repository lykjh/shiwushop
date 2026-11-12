package com.shiwushop.user.auth;

import com.shiwushop.common.auth.RateLimiter;

import com.shiwushop.common.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class LoginRateLimiter {

    /** 使用 Redis 执行令牌桶和风控次数限制。 */
    private final RateLimiter limiter;
    /** 登录限流令牌桶的 Redis 键前缀。 */
    private final String keyPrefix;
    /** 登录入口限流令牌每秒补充的数量。 */
    private final long tokensPerSecond;
    /** 登录入口令牌桶的容量，决定允许的短时突发请求数。 */
    private final long burst;

    /** 读取登录入口的令牌补充速率和突发容量，并拒绝无效配置。 */
    public LoginRateLimiter(RateLimiter limiter,
                            @Value("${shop.security.login.key-prefix}") String keyPrefix,
                            @Value("${shop.security.login.tokens-per-second}") long tokensPerSecond,
                            @Value("${shop.security.login.burst}") long burst) {
        if (tokensPerSecond < 1 || burst < 1) {
            throw new IllegalArgumentException("登录令牌桶参数必须大于零");
        }
        this.limiter = limiter;
        this.keyPrefix = keyPrefix;
        this.tokensPerSecond = tokensPerSecond;
        this.burst = burst;
    }

    /**
     * 对单个出口的登录入口流量使用令牌桶保护；桶耗尽时返回 429 和重试秒数。
     * 这里只限制请求速率，账号撞库风险由失败行为规则单独判断。
     */
    public void check(String remoteAddress) {
        // 桶限制瞬时入口流量；账号是否需要滑块只看失败行为。
        long retry = limiter.tokenBucketRetrySeconds(
                keyPrefix + ":bucket:" + limiter.digest(remoteAddress), tokensPerSecond, burst);
        if (retry > 0) {
            throw new BusinessException(429, "登录请求过于频繁，请稍后再试",
                    Map.of("retryAfterSeconds", retry), null);
        }
    }
}
