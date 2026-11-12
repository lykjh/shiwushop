package com.shiwushop.user.service;

import com.shiwushop.user.dto.user.UserProfileUpdateDTO;
import com.shiwushop.user.vo.user.UserProfileVO;

/** 读取和更新当前账号的个人资料。 */
public interface UserProfileService {
    /** 只读取当前有效账号的资料。 */
    UserProfileVO get(Long userId);

    /** 昵称头像整体替换；邮箱只在明确提供时改写，保护旧客户端已保存的邮箱。 */
    UserProfileVO update(Long userId, UserProfileUpdateDTO request);
}
