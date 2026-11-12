package com.shiwushop.user.service;

/** 短信渠道边界；测试可替换渠道，不改登录业务。 */
public interface SmsSender {
    /** 缺少任一渠道配置时，所有发码请求统一返回服务不可用。 */
    boolean configured();

    /** 传入本地生成的验证码，由 Redis 负责一次性校验；渠道未接受时不激活挑战。 */
    void send(String phone, String code);
}
