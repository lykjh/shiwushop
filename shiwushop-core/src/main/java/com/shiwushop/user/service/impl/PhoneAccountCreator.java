package com.shiwushop.user.service.impl;

import com.shiwushop.user.entity.status.AccountRole;
import com.shiwushop.user.entity.status.AccountStatus;
import com.shiwushop.user.entity.user.UserAccount;
import com.shiwushop.user.entity.user.UserProfile;
import com.shiwushop.user.mapper.user.PhoneBindingMapper;
import com.shiwushop.user.mapper.user.UserAccountMapper;
import com.shiwushop.user.mapper.user.UserProfileMapper;
import com.shiwushop.common.privacy.PrivacyCipher;
import com.shiwushop.user.vo.user.LoginVO;
import com.shiwushop.common.logging.BusinessEventLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 一个数据库事务创建用户、账号和已验证手机号绑定。 */
@Service
@RequiredArgsConstructor
public class PhoneAccountCreator {
    /** 持久化用户公开资料及私有邮箱字段。 */
    private final UserProfileMapper profiles;
    /** 持久化登录账号状态、密码哈希和会话鉴权版本。 */
    private final UserAccountMapper accounts;
    /** 保存手机号密文和用于查找已绑定账号的摘要。 */
    private final PhoneBindingMapper bindings;
    /** 加密和解密业务私密字段。 */
    private final PrivacyCipher privacy;

    /** 任一步写入失败即回滚三张表，调用方在提交完成后再建立 Session。 */
    @Transactional(timeout = 30)
    public LoginVO create(String username, String passwordHash, String phone, String phoneDigest) {
        UserProfile profile = new UserProfile();
        profiles.insertEmpty(profile);
        UserAccount account = new UserAccount();
        account.setUserId(profile.getId());
        account.setUsername(username);
        account.setPasswordHash(passwordHash);
        account.setRole(AccountRole.USER);
        account.setStatus(AccountStatus.ACTIVE);
        accounts.insert(account);
        bindings.insert(profile.getId(), privacy.encrypt(profile.getId(), "login-phone", phone), phoneDigest);
        BusinessEventLog.committed("user", "sms_entry_register", "user", profile.getId());
        return new LoginVO(profile.getId(), username);
    }
}
