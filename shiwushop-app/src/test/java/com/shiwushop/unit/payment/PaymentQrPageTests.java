package com.shiwushop.unit.payment;

import com.shiwushop.common.BusinessException;
import com.shiwushop.payment.view.PaymentQrPage;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** 独立验证 Web 收银页渲染，交易服务的测试只验证付款数据及事务行为。 */
class PaymentQrPageTests {
    @Test
    void rendersSandboxQrAmountAndDeadline() {
        String html = PaymentQrPage.render("https://qr.alipay.com/payment", new BigDecimal("12.50"),
                LocalDateTime.of(2026, 11, 2, 18, 0), "ALIPAY_SANDBOX");
        assertTrue(html.contains("支付宝沙箱扫码支付"));
        assertTrue(html.contains("<svg"));
        assertTrue(html.contains("¥12.50"));
        assertTrue(html.contains("2026-11-02 18:00:00"));
        assertFalse(html.contains("https://qr.alipay.com/payment"), "二维码内容只编码进图形，不直接拼入 HTML");
    }

    @Test
    void qrSvgPreservesTheExactMatrixAndCompressesConsecutivePixels() throws Exception {
        String code = "https://qr.alipay.com/payment?order=购买" + "8".repeat(256);
        var matrix = new MultiFormatWriter().encode(code, BarcodeFormat.QR_CODE, 1, 1,
                Map.of(EncodeHintType.MARGIN, 4, EncodeHintType.CHARACTER_SET, "UTF-8"));
        String html = PaymentQrPage.render(code, BigDecimal.ONE, LocalDateTime.of(2026, 11, 2, 18, 0), "ALIPAY");
        assertTrue(html.contains("viewBox=\"0 0 " + matrix.getWidth() + " " + matrix.getHeight() + "\""));
        String path = html.split("<path fill=\"black\" d=\"")[1].split("\"")[0];
        var segments = Pattern.compile("M([0-9]+) ([0-9]+)h([0-9]+)v1h-([0-9]+)z").matcher(path);
        var actual = new BitMatrix(matrix.getWidth(), matrix.getHeight());
        int end = 0;
        while (segments.find()) {
            assertEquals(end, segments.start());
            int width = Integer.parseInt(segments.group(3));
            assertEquals(width, Integer.parseInt(segments.group(4)));
            actual.setRegion(Integer.parseInt(segments.group(1)), Integer.parseInt(segments.group(2)), width, 1);
            end = segments.end();
        }
        assertEquals(path.length(), end);
        assertEquals(matrix, actual);
        System.out.printf("QR svg path characters=%d%n", path.length());
        assertTrue(path.length() < matrix.getWidth() * matrix.getHeight() * 4);
    }

    @Test
    void productionPageUsesProductionInstructions() {
        String html = PaymentQrPage.render("https://qr.alipay.com/payment", BigDecimal.ONE,
                LocalDateTime.of(2026, 11, 2, 18, 0), "ALIPAY");
        assertTrue(html.contains("请使用支付宝 App 扫码付款"));
        assertFalse(html.contains("沙箱"));
    }

    @Test
    void unencodableQrContentReturnsServiceUnavailable() {
        var error = assertThrows(BusinessException.class, () -> PaymentQrPage.render("A".repeat(5000), BigDecimal.ONE,
                LocalDateTime.of(2026, 11, 2, 18, 0), "ALIPAY"));
        assertEquals(503, error.getCode());
    }
}
