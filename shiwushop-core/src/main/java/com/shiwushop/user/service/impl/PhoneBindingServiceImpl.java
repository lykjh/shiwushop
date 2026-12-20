package com.shiwushop.user.service.impl;

import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.user.auth.AccountAuthCache;
import com.shiwushop.user.auth.PhoneLookup;
import com.shiwushop.user.auth.SmsChallengeStore;
import com.shiwushop.user.entity.status.AccountStatus;
import com.shiwushop.user.entity.user.UserAccount;
import com.shiwushop.user.mapper.user.PhoneBindingMapper;
import com.shiwushop.user.mapper.user.UserAccountMapper;
import com.shiwushop.common.privacy.PrivacyCipher;
import com.shiwushop.user.service.PhoneBindingService;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 绑定手机号时验证当前密码和一次性验证码，再更新唯一绑定。 */
@Service
@RequiredArgsConstructor
public class PhoneBindingServiceImpl implements PhoneBindingService {
    /** 本类日志记录器，供业务事件或故障诊断使用。 */
    private static final Logger log = LoggerFactory.getLogger(PhoneBindingServiceImpl.class);
    /** 手机号绑定短信的用途标识，与登录和重置密码验证码隔离。 */
    private static final String BIND = "bind";
    /** 以 BCrypt 保存密码哈希并校验提交的密码。 */
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    /** 计算手机号查找摘要并定位已绑定账号。 */
    private final PhoneLookup phones;
    /** 保存手机号密文和用于查找已绑定账号的摘要。 */
    private final PhoneBindingMapper bindings;
    /** 持久化登录账号状态、密码哈希和会话鉴权版本。 */
    private final UserAccountMapper accounts;
    /** 账号状态、角色检查和经营者资格。 */
    private final AccountAccess accountAccess;
    /** 读取和更新账号状态、角色与会话鉴权版本的 Redis 缓存。 */
    private final AccountAuthCache authCache;
    /** 加密和解密业务私密字段。 */
    private final PrivacyCipher privacy;
    /** 保存短信验证码挑战、发码冷却和核验次数。 */
    private final SmsChallengeStore challenges;
    /** 检查发码预算并向短信渠道发出验证码请求。 */
    private final SmsCodeDelivery delivery;

    /** 绑定码仅供已登录的有效账号申请。 */
    @Override
    public long sendCode(Long userId, String phone, String remoteAddress) {
        accountAccess.checkActive(userId);
        return delivery.send(phone, BIND, remoteAddress, true);
    }

    /** 在同一事务中更新绑定和鉴权版本，使原有会话失效。 */
    @Override
    @Transactional(timeout = 30)
    public void bind(Long userId, String currentPassword, String phone, String code) {
        UserAccount account = accounts.lockById(userId);
        if (account == null || account.getStatus() != AccountStatus.ACTIVE)
            throw new BusinessException(401, "请重新登录");
        if (!passwords.matches(currentPassword, account.getPasswordHash()))
            throw new BusinessException(401, "当前密码错误");
        String digest = phones.digest(phone);
        if (!challenges.consume(digest, BIND, phones.codeMac(BIND, digest, code))) {
            log.info("sms purpose=bind outcome=invalid_code");
            throw new BusinessException(401, "验证码无效或已过期");
        }

        byte[] ciphertext = privacy.encrypt(userId, "login-phone", phone);
        authCache.blockUntilTransactionEnds(userId,
                new AccountAuthCache.State(AccountStatus.ACTIVE, account.getAuthVersion() + 1));
        try {
            if (bindings.lockByUserId(userId) == null)
                bindings.insert(userId, ciphertext, digest);
            else
                bindings.update(userId, ciphertext, digest);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "手机号已绑定其他账号");
        }
        if (accounts.bumpAuthVersion(userId, account.getAuthVersion()) != 1)
            throw new BusinessException(409, "账号已变更，请重试");
        BusinessEventLog.committed("user", "phone_bound", "user", userId);
    }
}
