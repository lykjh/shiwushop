package com.shiwushop.payment.service.impl;

import com.shiwushop.payment.service.PaymentBillService;
import com.shiwushop.common.BusinessException;
import com.shiwushop.common.logging.BusinessEventLog;
import com.shiwushop.payment.entity.PaymentBill;
import com.shiwushop.payment.mapper.PaymentBillMapper;
import com.shiwushop.payment.service.BillDownloadGateway;
import com.shiwushop.payment.vo.PaymentBillVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class PaymentBillServiceImpl implements PaymentBillService {
    /** 本类日志记录器，供业务事件或故障诊断使用。 */
    private static final Logger log = LoggerFactory.getLogger(PaymentBillServiceImpl.class);
    /** 保存渠道账单文件和账单日的元数据。 */
    private final PaymentBillMapper bills;
    /** 已配置支付宝客户端获取当日业务账单地址。 */
    private final BillDownloadGateway gateway;
    /** 从可信账单地址下载文件并限制响应体大小。 */
    private final BillFileDownloader downloader;
    /** 管理业务读写所使用的数据库事务。 */
    private final PlatformTransactionManager transactions;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock businessClock;
    /** 本地支付渠道账单文件的存储根目录，默认 ./local-data/payment-bills。 */
    @Value("${shop.payment.bill-root:./local-data/payment-bills}")
    private String storageRoot;
    /** 单个支付渠道账单文件允许的最大大小，单位为字节，默认 10485760。 */
    @Value("${shop.payment.bill-max-bytes:10485760}")
    private long maxBytes = 10485760;

    public PaymentBillServiceImpl(PaymentBillMapper bills, BillDownloadGateway gateway, BillFileDownloader downloader,
                                  PlatformTransactionManager transactions, Clock businessClock) {
        this.bills = bills;
        this.gateway = gateway;
        this.downloader = downloader;
        this.transactions = transactions;
        this.businessClock = businessClock;
    }

    /** 外部下载和文件写入位于事务外，数据库唯一约束仲裁并发账单。 */
    @Override
    public PaymentBillVO download(LocalDate date, Long actor) {
        byte[] data = downloader.download(gateway.billDownloadUrl(date));
        PaymentBill bill = downloadedBill(date, actor, data);
        Path root = Path.of(storageRoot).toAbsolutePath().normalize();
        Path file = root.resolve(bill.getStorageKey());
        boolean created = false;
        boolean committed = false;
        try {
            Files.createDirectories(root);
            Files.createFile(file);
            created = true;
            Files.write(file, data, StandardOpenOption.WRITE);
            new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
                bills.insert(bill);
                BusinessEventLog.committed("payment", "bill_downloaded", "payment_bill", bill.getId());
            });
            committed = true;
        } catch (DuplicateKeyException e) {
            PaymentBill previous = bills.findDaily(bill.getChannel(), bill.getAppId(), bill.getSellerId(), date);
            if (previous == null || !bill.getSha256().equals(previous.getSha256()))
                throw new BusinessException(409, "该日期账单内容冲突", e);
            return PaymentBillVO.from(previous);
        } catch (IOException e) {
            throw new BusinessException(503, "账单无法保存", e);
        } finally {
            if (created && !committed)
                discardFile(file);
        }
        return PaymentBillVO.from(bills.selectById(bill.getId()));
    }

    private PaymentBill downloadedBill(LocalDate date, Long actor, byte[] data) {
        PaymentBill bill = new PaymentBill();
        bill.setChannel(gateway.channel());
        bill.setAppId(gateway.appId());
        bill.setSellerId(gateway.sellerId());
        bill.setBillType("trade");
        bill.setBillDate(date);
        bill.setSha256(sha256(data));
        bill.setStorageKey(UUID.randomUUID().toString());
        bill.setByteSize((long) data.length);
        bill.setStatus("DOWNLOADED_UNPARSED");
        bill.setDownloadedBy(actor);
        bill.setDownloadedAt(LocalDateTime.now(businessClock));
        return bill;
    }

    private void discardFile(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("账单临时文件清理失败 key={} error={}", file.getFileName(), e.getClass().getSimpleName());
        }
    }

    /** 管理员凭批次查询摘要，不暴露内部存储键。 */
    @Override
    public PaymentBillVO detail(Long id) {
        return PaymentBillVO.from(requireBill(id));
    }

    /** 管理员按批次读取私密原文件，验证随机键、规范路径及文件大小。 */
    @Override
    public ByteArrayResource file(Long id) {
        PaymentBill bill = requireBill(id);
        String key = bill.getStorageKey();
        if (!key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new BusinessException(503, "账单暂时无法读取");
        Path root = Path.of(storageRoot).toAbsolutePath().normalize(), file = root.resolve(key).normalize();
        if (!file.getParent().equals(root) || Files.isSymbolicLink(file))
            throw new BusinessException(503, "账单暂时无法读取");
        try {
            if (!Files.isRegularFile(file) || Files.size(file) != bill.getByteSize() || bill.getByteSize() < 1 ||
                    bill.getByteSize() > maxBytes)
                throw new BusinessException(503, "账单暂时无法读取");
            byte[] data = Files.readAllBytes(file);
            if (data.length != bill.getByteSize() || data.length > maxBytes
                    || !sha256(data).equals(bill.getSha256()))
                throw new BusinessException(503, "账单暂时无法读取");
            return new ByteArrayResource(data);
        } catch (IOException e) {
            throw new BusinessException(503, "账单暂时无法读取", e);
        }
    }

    private PaymentBill requireBill(Long id) {
        PaymentBill bill = bills.selectById(id);
        if (bill == null)
            throw new BusinessException(404, "账单不存在");
        return bill;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
