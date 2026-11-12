package com.shiwushop.merchant.vo.shop;

/**
 * @param consignee 收货人姓名
 * @param phone 用户提交或已绑定的手机号
 * @param province 收件地址所在的省级行政区
 * @param city 收件地址所在的市
 * @param district 收件地址所在的区或县
 * @param detail 业务详情
 */
public record ReturnDestinationVO(
    /** 收货人姓名。 */
    String consignee,
    /** 手机号。 */
    String phone,
    /** 地址所在省份。 */
    String province,
    /** 地址所在城市。 */
    String city,
    /** 地址所在区县。 */
    String district,
    /** 详细地址。 */
    String detail
) {
}
