package com.shiwushop.user.vo.user;

/**
 * @param id 当前记录的主键 ID
 * @param username 登录账号的用户名
 * @param role 当前账号或业务主体的角色代码
 * @param phoneMasked 脱敏后的手机号，供页面展示
 */
public record UserInfoVO(
    /** 当前记录 ID。 */
    Long id,
    /** 登录用户名。 */
    String username,
    /** 账号权限角色，与会员等级无关。 */
    String role,
    /** 脱敏手机号。 */
    String phoneMasked
) {
}
