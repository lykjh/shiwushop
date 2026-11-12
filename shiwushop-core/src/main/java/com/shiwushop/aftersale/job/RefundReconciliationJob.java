package com.shiwushop.aftersale.job;

import com.shiwushop.aftersale.service.AfterSaleService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RefundReconciliationJob {
    /** 处理买家的售后申请、退货，以及商家和平台的审核与退款。 */
    private final AfterSaleService afterSaleService;

    /** 定期委托售后服务核对渠道结果未知的退款。 */
    @Scheduled(initialDelayString = "${shop.payment.refund-scan-delay-ms}",
            fixedDelayString = "${shop.payment.refund-scan-delay-ms}", scheduler = "refundReconciliationScheduler")
    public void reconcile() {
        afterSaleService.reconcileUnknown();
    }
}
