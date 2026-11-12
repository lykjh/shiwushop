package com.shiwushop.user.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * @param phone 用户提交或已绑定的手机号
 * @param code 用户为当前短信挑战提交的六位验证码
 */
public record SmsCodeDTO(
    /** 手机号。 */
    @NotBlank @Pattern(regexp = "^1[3-9][0-9]{9}$", message = "手机号格式错误") String phone,
    /** 短信验证码。 */
    @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "验证码格式错误") String code
) {
}
