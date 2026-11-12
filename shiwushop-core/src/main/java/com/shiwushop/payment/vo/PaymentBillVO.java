package com.shiwushop.payment.vo;

import com.shiwushop.payment.entity.PaymentBill;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * @param id 支付账单 ID
 * @param channel 支付或发起业务所用的渠道代码
 * @param appId 渠道应用 ID
 * @param sellerId 支付渠道的收款商户 ID
 * @param billType 渠道账单的类型
 * @param billDate 渠道账单对应的业务日期
 * @param sha256 文件内容或数据的 SHA-256 摘要
 * @param byteSize 文件的大小，单位为字节
 * @param status 支付账单当前的状态
 * @param downloadedBy 下载账单的用户 ID
 * @param downloadedAt 账单文件的下载时间
 */
public record PaymentBillVO(
    /** 渠道账单 ID。 */
    Long id,
    /** 支付渠道。 */
    String channel,
    /** 支付渠道应用标识。 */
    String appId,
    /** 支付渠道收款商户标识。 */
    String sellerId,
    /** 渠道账单类型。 */
    String billType,
    /** 支付渠道账单所属日期。 */
    LocalDate billDate,
    /** 文件内容的 SHA-256 摘要。 */
    String sha256,
    /** 文件大小，单位字节。 */
    Long byteSize,
    /** 账单处理状态；DOWNLOADED_UNPARSED 表示已下载、尚未解析。 */
    String status,
    /** 发起账单下载的用户 ID。 */
    Long downloadedBy,
    /** 账单下载时间。 */
    LocalDateTime downloadedAt
) {
    public static PaymentBillVO from(PaymentBill b) {
        return new PaymentBillVO(b.getId(), b.getChannel(), b.getAppId(), b.getSellerId(), b.getBillType(),
                b.getBillDate(), b.getSha256(), b.getByteSize(), b.getStatus(), b.getDownloadedBy(),
                b.getDownloadedAt());
    }
}
