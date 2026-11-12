package com.shiwushop.payment.service;

import java.time.LocalDate;

/** 已配置支付宝客户端获取当日业务账单地址。 */
public interface BillDownloadGateway {
    /** 从受信 SDK 请求业务账单下载地址，不记录签名链接。 */
    String billDownloadUrl(LocalDate date);

    /** 返回当前渠道配置的支付宝应用 ID。 */
    String appId();

    /** 返回当前渠道配置的支付宝商户 ID。 */
    String sellerId();

    /** 根据网关地址标识正式支付宝或沙箱渠道。 */
    String channel();
}
