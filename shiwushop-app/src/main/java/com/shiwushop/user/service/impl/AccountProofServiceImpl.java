package com.shiwushop.user.service.impl;

import com.shiwushop.user.service.AccountProofService;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.privacy.PrivacyCipher;
import com.shiwushop.user.auth.PhoneLookup;
import com.shiwushop.user.auth.SmsChallengeStore;
import com.shiwushop.user.mapper.user.PhoneBindingMapper;
import com.shiwushop.user.service.AccountAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
@RequiredArgsConstructor
public class AccountProofServiceImpl implements AccountProofService {
    /** 账号状态、角色检查和经营者资格。 */
    private final AccountAccess access;
    /** 保存手机号密文和用于查找已绑定账号的摘要。 */
    private final PhoneBindingMapper bindings;
    /** 加密和解密业务私密字段。 */
    private final PrivacyCipher privacy;
    /** 计算手机号查找摘要并定位已绑定账号。 */
    private final PhoneLookup phones;
    /** 保存短信验证码挑战、发码冷却和核验次数。 */
    private final SmsChallengeStore challenges;
    /** 检查发码预算并向短信渠道发出验证码请求。 */
    private final SmsCodeDelivery delivery;
    /** 以 BCrypt 保存密码哈希并校验提交的密码。 */
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();

    @Override
    public long sendCode(Long userId, String purpose, String remoteAddress) {
        String phone = boundPhone(userId);
        return delivery.send(phone, purpose, remoteAddress, true);
    }

    @Override
    public void verify(Long userId, String purpose, String password, String code) {
        if ((password == null || password.isBlank()) == (code == null || code.isBlank()))
            throw new BusinessException(400, "请选择一种身份验证方式");
        if (password != null && !password.isBlank()) {
            if (password.getBytes(StandardCharsets.UTF_8).length > 72
                    || !passwords.matches(password, access.requireActive(userId).getPasswordHash()))
                throw new BusinessException(401, "当前密码错误");
            return;
        }
        if (code == null || !code.matches("[0-9]{6}"))
            throw new BusinessException(400, "验证码格式错误");
        String phone = boundPhone(userId);
        String digest = phones.digest(phone);
        if (!challenges.consume(digest, purpose, phones.codeMac(purpose, digest, code)))
            throw new BusinessException(401, "验证码无效或已过期");
    }

    private String boundPhone(Long userId) {
        access.requireActive(userId);
        PhoneBindingMapper.PhonePrivate bound = bindings.findPhone(userId);
        if (bound == null || bound.getCiphertext() == null)
            throw new BusinessException(409, "请先绑定手机号");
        return privacy.decrypt(userId, "login-phone", bound.getKeyVersion(), bound.getCiphertext());
    }
}
