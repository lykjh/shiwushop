package com.shiwushop.user.vo.user;

/**
 * @param nickname 用户在商城展示的昵称
 * @param avatarMediaId 用户头像对应的媒体 ID
 * @param email 用户的邮箱地址
 */
public record UserProfileVO(
    /** 用户昵称。 */
    String nickname,
    /** 头像媒体 ID。 */
    Long avatarMediaId,
    /** 用户普通联系邮箱，不作为登录凭证。 */
    String email
) {
}
