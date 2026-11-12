package com.shiwushop.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shiwushop.user.service.AccountAccess;
import com.shiwushop.user.auth.AuthRiskLimiter;
import com.shiwushop.user.auth.LoginRateLimiter;
import com.shiwushop.user.dto.user.LoginDTO;
import com.shiwushop.user.entity.status.AccountStatus;
import com.shiwushop.user.entity.user.UserAccount;
import com.shiwushop.user.mapper.user.UserAccountMapper;
import com.shiwushop.user.service.LoginService;
import com.shiwushop.user.vo.user.LoginVO;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.captcha.CaptchaService;
import com.shiwushop.common.logging.BusinessEventLog;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.session.FindByIndexNameSessionRepository;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LoginServiceImpl implements LoginService {
    /** 持久化登录账号状态、密码哈希和会话鉴权版本。 */
    private final UserAccountMapper userAccountMapper;
    /** 账号状态、角色检查和经营者资格。 */
    private final AccountAccess accountAccess;
    /** 检查登录入口是否还有可用请求令牌。 */
    private final LoginRateLimiter loginRateLimiter;
    /** 按账号、会话与共享出口的风险决定挑战或限制。 */
    private final AuthRiskLimiter authRiskLimiter;
    /** 提供滑块图像、轨迹验证和一次性凭证消费。 */
    private final CaptchaService captchaService;
    /** 以 BCrypt 保存密码哈希并校验提交的密码。 */
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    /**
     * 检查登录入口额度与风险，达到挑战条件时验证当前 Session 的滑块凭证。
     * 账号或密码错误才记为失败；成功后清除失败状态、轮换 Session ID 并写入身份。
     */
    @Override
    public LoginVO login(LoginDTO dto, HttpServletRequest request) {
        loginRateLimiter.check(request.getRemoteAddr());/**有问题*/
        HttpSession session = request.getSession(true);
        boolean captchaRequired = authRiskLimiter.loginRequiresCaptcha(dto.getUsername(), request);
        String proof = dto.getCaptchaProof();
        if (proof == null || proof.isBlank()) {
            if (captchaRequired)
                throw new BusinessException(403, "请先完成滑块验证",
                        Map.of("state", "CAPTCHA_REQUIRED"), null);
        } else {
            // 提交的凭证必须属于当前 Session，且只能使用一次。
            captchaService.consumeLoginProof(proof, session.getId());
        }
        LoginVO loginVO;
        try {
            loginVO = authenticate(dto);
        } catch (BusinessException e) {
            if (e.getCode() == 401)
                authRiskLimiter.recordLoginFailure(dto.getUsername(), request);
            throw e;
        }
        // 换 Session ID 前清除旧 Session 对应的失败计数。
        authRiskLimiter.recordLoginSuccess(dto.getUsername(), request);
        request.changeSessionId();
        session.setAttribute("userId", loginVO.getId());
        session.setAttribute("authVersion", accountAccess.requireActive(loginVO.getId()).getAuthVersion());
        session.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, loginVO.getId().toString());
        session.setAttribute("sessionRef", UUID.randomUUID().toString());
        BusinessEventLog.committed("user", "login", "user", loginVO.getId());
        return loginVO;
    }

    /** 账号不存在、停用或密码错误统一返回 401，避免暴露账号状态。 */
    private LoginVO authenticate(LoginDTO dto) {
        UserAccount account = userAccountMapper.selectOne(
                new LambdaQueryWrapper<UserAccount>().eq(UserAccount::getUsername, dto.getUsername()));
        if (account == null || account.getStatus() != AccountStatus.ACTIVE
                || dto.getPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !encoder.matches(dto.getPassword(), account.getPasswordHash()))
            throw new BusinessException(401, "账号或密码错误");
        return new LoginVO(account.getUserId(), account.getUsername());
    }
}
