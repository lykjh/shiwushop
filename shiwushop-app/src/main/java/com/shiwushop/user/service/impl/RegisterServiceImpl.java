package com.shiwushop.user.service.impl;

import com.shiwushop.user.auth.AuthRiskLimiter;
import com.shiwushop.user.auth.RegisterRateLimiter;
import com.shiwushop.user.dto.user.RegisterDTO;
import com.shiwushop.user.entity.status.AccountRole;
import com.shiwushop.user.entity.status.AccountStatus;
import com.shiwushop.user.entity.user.UserAccount;
import com.shiwushop.user.entity.user.UserProfile;
import com.shiwushop.user.mapper.user.UserAccountMapper;
import com.shiwushop.user.mapper.user.UserProfileMapper;
import com.shiwushop.user.service.RegisterService;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.auth.BrowserFlow;
import com.shiwushop.common.captcha.CaptchaService;
import com.shiwushop.common.logging.BusinessEventLog;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class RegisterServiceImpl implements RegisterService {
    /** 持久化用户公开资料及私有邮箱字段。 */
    private final UserProfileMapper userProfileMapper;
    /** 持久化登录账号状态、密码哈希和会话鉴权版本。 */
    private final UserAccountMapper userAccountMapper;
    /** 检查注册入口是否还有可用请求令牌。 */
    private final RegisterRateLimiter registerRateLimiter;
    /** 按账号、会话与共享出口的风险决定挑战或限制。 */
    private final AuthRiskLimiter authRiskLimiter;
    /** 提供滑块图像、轨迹验证和一次性凭证消费。 */
    private final CaptchaService captchaService;
    /** 以 BCrypt 保存密码哈希并校验提交的密码。 */
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    /**
     * 注册入口先过流量保护和滑块验证，再在同一事务中创建用户资料与账号。
     * 只有滑块凭证无效才增加注册风险失败数；用户名冲突和密码格式错误不计入。
     */
    @Override
    @Transactional
    public void register(RegisterDTO dto, HttpServletRequest request) {
        registerRateLimiter.check(request.getRemoteAddr());
        String browserId = BrowserFlow.requireId(request);
        authRiskLimiter.registerRequiresCaptcha(request);
        String proof = dto.getCaptchaProof();
        if (proof == null || proof.isBlank()) {
            throw new BusinessException(403, "请先完成滑块验证", Map.of("state", "CAPTCHA_REQUIRED"), null);
        }
        try {
            captchaService.consumeLoginProof(proof, browserId);
        } catch (BusinessException e) {
            if (e.getCode() == 400)
                authRiskLimiter.recordRegisterFailure(request);
            throw e;
        }
        // 密码格式和用户名冲突不属于滑块失败，不增加风控失败次数。
        realRegister(dto);
    }

    /**
     * 写入用户资料及 BCrypt 密码哈希，不保存明文密码。
     * 并发用户名冲突交给数据库唯一约束裁决，异常转换为稳定的 409 响应。
     */
    void realRegister(RegisterDTO dto) {
        UserProfile profile = new UserProfile();
        userProfileMapper.insertEmpty(profile);
        UserAccount account = new UserAccount();
        account.setUserId(profile.getId());
        account.setUsername(dto.getUsername());
        account.setPasswordHash(encoder.encode(dto.getPassword()));
        account.setRole(AccountRole.USER);
        account.setStatus(AccountStatus.ACTIVE);
        try {
            userAccountMapper.insert(account);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "账号已存在", e);
        }
        BusinessEventLog.committed("user", "register", "user", account.getUserId());
    }
}
