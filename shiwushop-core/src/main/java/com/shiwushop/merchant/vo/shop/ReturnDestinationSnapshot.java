package com.shiwushop.merchant.vo.shop;

/**
 * @param shopId 店铺 ID
 * @param keyVersion 加密或摘要所用密钥的版本
 * @param consigneeCiphertext 加密后的收货人姓名
 * @param phoneCiphertext 加密保存的手机号
 * @param province 收件地址所在的省级行政区
 * @param city 收件地址所在的市
 * @param district 收件地址所在的区或县
 * @param detailCiphertext 加密后的详细地址
 */
public record ReturnDestinationSnapshot(
    /** 所属店铺 ID。 */
    Long shopId,
    /** 隐私数据加密密钥版本。 */
    int keyVersion,
    /** 收货人姓名密文。 */
    byte[] consigneeCiphertext,
    /** 手机号密文。 */
    byte[] phoneCiphertext,
    /** 地址所在省份。 */
    String province,
    /** 地址所在城市。 */
    String city,
    /** 地址所在区县。 */
    String district,
    /** 详细地址密文。 */
    byte[] detailCiphertext
) {
}
