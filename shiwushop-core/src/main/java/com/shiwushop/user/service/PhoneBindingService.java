package com.shiwushop.user.service;

/** 处理已登录用户的手机号绑定和会话鉴权版本更新。 */
public interface PhoneBindingService {
    /** 绑定码仅供已登录的有效账号申请。 */
    long sendCode(Long userId, String phone, String remoteAddress);

    /** 在同一事务中更新绑定和鉴权版本，使原有会话失效。 */
    void bind(Long userId, String currentPassword, String phone, String code);
}
