package com.shiwushop.common.captcha;

import com.shiwushop.common.auth.RateLimiter;

import com.shiwushop.common.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

@Component
@RequiredArgsConstructor
public class CaptchaProofStore {

    /** 滑块已使用标记和登录验证凭证的 Redis 有效期2分钟。 */
    private static final Duration TTL = Duration.ofMinutes(2);
    /** 滑块已使用标记的 Redis 键前缀，后接 captchaId 摘要，防止重复签发凭证。 */
    private static final String USED_PREFIX = "shiwushop:captcha:used:";
    /** 登录滑块凭证的 Redis 键前缀，后接凭证摘要，值为绑定的 Session 摘要。 */
    private static final String PROOF_PREFIX = "shiwushop:captcha:login:proof:";

    /** 使用字符串键值和 Lua 脚本访问 Redis。 */
    private final StringRedisTemplate redis;
    /** 使用 Redis 执行令牌桶和风控次数限制。 */
    private final RateLimiter rateLimiter;
    /** 生成一次性滑块验证凭证。 */
    private final SecureRandom random = new SecureRandom();

    /** 先标记原滑块已使用，再保存与 Session 摘要绑定的随机短期凭证。 */
    public String issue(String captchaId, String sessionId) {
        try {
            String usedKey = USED_PREFIX + rateLimiter.digest(captchaId);
            Boolean first = redis.opsForValue().setIfAbsent(usedKey, "1", TTL);
            if (!Boolean.TRUE.equals(first)) {
                throw new BusinessException(400, "滑块验证已使用，请重新获取");
            }

            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String proof = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

            redis.opsForValue().set(PROOF_PREFIX + rateLimiter.digest(proof), rateLimiter.digest(sessionId), TTL);

            return proof;
        } catch (DataAccessException e) {
            throw new BusinessException(503, "验证服务暂时不可用", e);
        }
    }

    /** 原子读取并删除凭证；仅签发时的 Session 可消费一次。 */
    public void consume(String proof, String sessionId) {

        if (proof == null || !proof.matches("[A-Za-z0-9_-]{43}")) {
            throw new BusinessException(400, "请重新完成滑块验证");
        }

        try {
            // GET DEL 是一次原子操作；并发请求只能有一个取得该 proof。
            String owner = redis.opsForValue().getAndDelete(PROOF_PREFIX + rateLimiter.digest(proof));
            if (owner == null || !owner.equals(rateLimiter.digest(sessionId))) {
                throw new BusinessException(400, "滑块验证已失效，请重新获取");
            }
        } catch (DataAccessException e) {
            throw new BusinessException(503, "验证服务暂时不可用", e);
        }
    }
}
