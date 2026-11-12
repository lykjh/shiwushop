package com.shiwushop.user.service.impl;
/*
  多会话管理”——对同一个用户账号下的多个登录会话做查看、发码、吊销。
 */
import com.shiwushop.common.BusinessException;
import com.shiwushop.user.dto.user.AccountProofDTO;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class UserSessionService {
    /** 撤销登录会话时二次验证凭据的用途标识。 */
    private static final String PURPOSE = "session-revoke";
    /** 按需取得用于按账号查询登录会话的 Session 仓储。 */
    private final ObjectProvider<FindByIndexNameSessionRepository<? extends Session>> repositories;
    /** 验证当前账号提供的密码或手机号凭证。 */
    private final AccountProofService proof;

    /**
     * @param sessionRef 客户端用于区分会话的引用
     * @param createdAt 记录的创建时间
     * @param lastAccessedAt 会话最近一次访问的时间
     * @param expiresAt 凭证、活动资格或记录的失效时间
     * @param current 当前读取到的记录
     */
    public record SessionView(
        /** 供本人会话管理使用的会话引用。 */
        String sessionRef,
        /** 登录会话创建时间。 */
        Instant createdAt,
        /** 会话最近访问时间。 */
        Instant lastAccessedAt,
        /** 依据最近访问时间和闲置期限计算的会话过期时间。 */
        Instant expiresAt,
        /** 是否为当前请求所使用的登录会话。 */
        boolean current
    ) {
    }
    /**列出所有属于我的会话*/
    public List<SessionView> list(Long userId, HttpSession current) {
        return own(userId).values().stream()
                .filter(session -> !session.isExpired() && session.getAttribute("sessionRef") instanceof String)
                .map(session -> new SessionView(session.getAttribute("sessionRef"), session.getCreationTime(),
                        session.getLastAccessedTime(), session.getLastAccessedTime().plus(session.getMaxInactiveInterval()),
                        session.getId().equals(current.getId())))
                .sorted(Comparator.comparing(SessionView::createdAt).reversed()).toList();
    }
    /**为“吊销”这个动作准备凭据*/
    public void sendCode(Long userId, String remoteAddress) {
        proof.sendCode(userId, PURPOSE, remoteAddress);
    }
    /**单独删除单个会话*/
    public void revoke(Long userId, HttpSession current, String ref, AccountProofDTO verification) {
        proof.verify(userId, PURPOSE, verification.currentPassword(), verification.smsVerification());
        for (Session session : own(userId).values()) {
            if (ref.equals(session.getAttribute("sessionRef")) && !session.isExpired()) {
                if (session.getId().equals(current.getId()))
                    throw new BusinessException(409, "当前会话请使用退出登录");
                repository().deleteById(session.getId());
                return;
            }
        }
        throw new BusinessException(404, "会话不存在");
    }
    /**批量删除*/
    public void revokeOthers(Long userId, HttpSession current, AccountProofDTO verification) {
        proof.verify(userId, PURPOSE, verification.currentPassword(), verification.smsVerification());
        for (Session session : own(userId).values()) {
            if (!session.getId().equals(current.getId()))
                repository().deleteById(session.getId());
        }
    }
    /** 这个用户自己的会话*/
    private Map<String, ? extends Session> own(Long userId) {
        return repository().findByPrincipalName(userId.toString());
    }

    private FindByIndexNameSessionRepository<? extends Session> repository() {
        var repository = repositories.getIfAvailable();
        if (repository == null)
            throw new BusinessException(503, "会话服务暂不可用");
        return repository;
    }
}
