package com.shiwushop.marketing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** 用原明细中从 1 开始的闭区间标识退货单位，保持分批退款的余分归属稳定。 */
public final class RefundUnits {
    private final BigDecimal payable;
    private final int quantity;
    private final BitSet used = new BitSet();

    public RefundUnits(BigDecimal payable, int quantity) {
        this.payable = payable;
        this.quantity = quantity;
    }

    /** from 和 to 均为原商品件号，cashMinor 按分计。 */
    public record Range(int from, int to, long cashMinor, long pointUnits) {}

    /** 每条历史明细必须完整、互不重叠，不能把缺失的区间当作可退件数。 */
    public void reserve(int expected, Range[] ranges) {
        if (ranges == null || ranges.length == 0)
            throw new IllegalStateException("缺少分摊明细");
        int count = 0;
        for (var range : ranges) {
            if (range == null || range.from() < 1 || range.from() > range.to() || range.to() > quantity)
                throw new IllegalStateException("退款区间超出商品件数");
            int next = used.nextSetBit(range.from());
            if (next >= 0 && next <= range.to())
                throw new IllegalStateException("退款区间重复占用");
            used.set(range.from(), range.to() + 1);
            count += range.to() - range.from() + 1;
        }
        if (count != expected)
            throw new IllegalStateException("退款区间与占用件数不一致");
    }

    /** 按原件号从小到大选取未占用的退款区间。 */
    public List<Range> select(int requested) {
        var ranges = new ArrayList<Range>();
        for (int cursor = 1; requested > 0; ) {
            int from = used.nextClearBit(cursor);
            if (from > quantity)
                throw new IllegalStateException("售后占用区间与可退数量不一致");
            int nextOccupied = used.nextSetBit(from);
            int last = nextOccupied < 0 ? quantity : nextOccupied - 1;
            int to = from + Math.min(last - from, requested - 1);
            long cash = PromotionAmounts.units(payable, quantity, from, to).movePointRight(2).longValueExact();
            ranges.add(new Range(from, to, cash, 0));
            requested -= to - from + 1;
            cursor = to + 1;
        }
        return ranges;
    }
}
