package com.shiwushop.user.service.impl;

import com.shiwushop.user.auth.PhoneLookup;
import com.shiwushop.user.auth.SmsChallengeStore;
import com.shiwushop.user.entity.status.AccountStatus;
import com.shiwushop.user.entity.user.UserAccount;
import com.shiwushop.user.mapper.user.PhoneBindingMapper;
import com.shiwushop.user.mapper.user.UserAccountMapper;
import com.shiwushop.user.service.SmsSender;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.auth.RateLimiter;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** 统一执行短信入口限额、挑战预留、发送与失败回滚。 */
@Component
@RequiredArgsConstructor
class SmsCodeDelivery {
    /** 本类日志记录器，供业务事件或故障诊断使用。 */
    private static final Logger log = LoggerFactory.getLogger(SmsCodeDelivery.class);
    /** 生成需要由本地签发的短信验证码。 */
    private final SecureRandom random = new SecureRandom();
    /** 计算手机号查找摘要并定位已绑定账号。 */
    private final PhoneLookup phones;
    /** 保存手机号密文和用于查找已绑定账号的摘要。 */
    private final PhoneBindingMapper bindings;
    /** 持久化登录账号状态、密码哈希和会话鉴权版本。 */
    private final UserAccountMapper accounts;
    /** 使用 Redis 执行令牌桶和风控次数限制。 */
    private final RateLimiter limiter;
    /** 保存短信验证码挑战、发码冷却和核验次数。 */
    private final SmsChallengeStore challenges;
    /** 短信渠道边界。 */
    private final SmsSender sender;

    /** 同一出口 IP 的短信发码令牌每秒补充数，默认每秒 2 个。 */
    @Value("${shop.sms.ip-tokens-per-second:2}")
    private long ipTokensPerSecond;
    /** 同一出口 IP 的短信发码令牌桶容量，默认 20 个。 */
    @Value("${shop.sms.ip-burst:20}")
    private long ipBurst;
    /** 手机号入口全站发码令牌每秒补充数，默认每秒 1 个。 */
    @Value("${shop.sms.entry-global-tokens-per-second:1}")
    private long entryGlobalRate;
    /** 手机号入口全站发码令牌桶容量，默认 20 个。 */
    @Value("${shop.sms.entry-global-burst:20}")
    private long entryGlobalBurst;

    @PostConstruct
    void validateLimits() {
        if (ipTokensPerSecond < 1 || ipBurst < 1 || entryGlobalRate < 1 || entryGlobalBurst < 1)
            throw new IllegalArgumentException("短信入口限额参数无效");
    }

    /** 渠道失败时删除预留挑战；发送额度仍视为已使用，避免反复冲击渠道。 */
    long send(String phone, String purpose, String remoteAddress, boolean binding) {
        if (!sender.configured())
            throw new BusinessException(503, "短信渠道未配置");
        long retry = limiter.tokenBucketRetrySeconds("shiwushop:sms:send:ip:" + limiter.digest(remoteAddress),
                ipTokensPerSecond, ipBurst);
        if (retry > 0)
            throw new BusinessException(429, "验证码发送过于频繁",
                    Map.of("retryAfterSeconds", retry), null);
        String digest = phones.digest(phone);
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String token = UUID.randomUUID().toString();
        challenges.reserve(digest, purpose, token, phones.codeMac(purpose, digest, code));

        if (!binding) {
            Long userId = bindings.findUserId(digest);
            UserAccount account = userId == null ? null : accounts.selectById(userId);
            if (account == null || account.getStatus() != AccountStatus.ACTIVE) {
                challenges.abort(digest, purpose, token);
                log.info("sms purpose={} outcome=not_eligible", purpose);
                return challenges.cooldownSeconds();
            }
        }
        if ("entry".equals(purpose) || "password-reset".equals(purpose)) {
            long globalRetry;
            try {
                globalRetry = limiter.tokenBucketRetrySeconds("shiwushop:sms:entry:global",
                        entryGlobalRate, entryGlobalBurst);
            } catch (RuntimeException e) {
                challenges.cancelBeforeSend(digest, purpose, token);
                throw e;
            }
            if (globalRetry > 0) {
                challenges.cancelBeforeSend(digest, purpose, token);
                throw new BusinessException(429, "验证码发送过于频繁",
                        Map.of("retryAfterSeconds", globalRetry), null);
            }
        }
        try {
            sender.send(phone, code);
            challenges.activate(digest, purpose, token);
            log.info("sms purpose={} outcome=sent", purpose);
        } catch (RuntimeException e) {
            challenges.abort(digest, purpose, token);
            log.warn("sms purpose={} outcome=delivery_unconfirmed error={}", purpose,
                    e.getClass().getSimpleName());
            throw e;
        }
        return challenges.cooldownSeconds();
    }
}
