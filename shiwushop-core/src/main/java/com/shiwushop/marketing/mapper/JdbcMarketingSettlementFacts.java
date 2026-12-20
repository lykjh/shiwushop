package com.shiwushop.marketing.mapper;

import com.shiwushop.marketing.service.MarketingSettlementFacts;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class JdbcMarketingSettlementFacts implements MarketingSettlementFacts {
    /** 使用当前数据库连接执行 SQL 和映射结果。 */
    private final NamedParameterJdbcTemplate jdbc;

    @Override
    public Map<Long, Snapshot> snapshots(List<Long> orderIds) {
        if (orderIds.isEmpty())
            return Map.of();
        var params = Map.of("ids", orderIds);
        Map<Long, Snapshot> result = new HashMap<>();
        jdbc.query("""
                SELECT o.id,
                       COALESCE(SUM(IF(a.benefit_kind NOT IN ('GIFT_COST','POINTS_COST'),a.amount,0)),0),
                       COALESCE(SUM(IF(a.benefit_kind NOT IN ('GIFT_COST','POINTS_COST'),a.platform_amount,0)),0),
                       COALESCE(SUM(IF(a.benefit_kind NOT IN ('GIFT_COST','POINTS_COST'),a.merchant_amount,0)),0),
                       COALESCE(SUM(IF(a.benefit_kind IN ('GIFT_COST','POINTS_COST'),a.platform_amount,0)),0),
                       COALESCE(SUM(a.benefit_kind IN ('GIFT_COST','POINTS_COST')),0),
                       COALESCE(SUM(a.benefit_kind='GIFT_COST'),0),
                       COALESCE(SUM(a.benefit_kind='POINTS_COST'),0),
                       COALESCE(SUM(a.benefit_kind IN ('GIFT_COST','POINTS_COST') AND
                           (a.unit_cost_amount IS NULL OR a.unit_cost_amount*i.quantity<>a.amount)),0)
                FROM orders o
                LEFT JOIN order_items i ON i.order_id=o.id
                LEFT JOIN order_promotion_allocations a ON a.order_item_id=i.id
                WHERE o.id IN (:ids) GROUP BY o.id
                """, params, rs -> {
            var totals = new Totals(rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
                    rs.getBigDecimal(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9));
            result.put(rs.getLong(1), new Snapshot(totals, new ArrayList<>()));
        });
        jdbc.query("""
                SELECT c.order_id,c.id,
                       COALESCE(SUM(IF(a.benefit_key='BASE',a.cash_refund_amount,0)),0),
                       COALESCE(SUM(IF(p.benefit_kind NOT IN ('GIFT_COST','POINTS_COST'),
                           a.platform_reversal_amount,0)),0),
                       COALESCE(SUM(IF(p.benefit_kind IN ('GIFT_COST','POINTS_COST'),
                           a.platform_reversal_amount,0)),0),
                       COALESCE(SUM(a.benefit_key='BASE'),0),COUNT(DISTINCT ai.id),
                       COALESCE(SUM(a.status='PENDING'),0)
                FROM after_sale_cases c
                LEFT JOIN after_sale_items ai ON ai.case_id=c.id
                LEFT JOIN marketing_refund_allocations a ON a.after_sale_item_id=ai.id
                LEFT JOIN order_promotion_allocations p ON p.id=a.promotion_allocation_id
                WHERE c.order_id IN (:ids) GROUP BY c.order_id,c.id ORDER BY c.order_id,c.id
                """, params, rs -> {
            var share = new Reversal(rs.getLong(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
                    rs.getBigDecimal(5), rs.getInt(6), rs.getInt(7), rs.getInt(8));
            result.get(rs.getLong(1)).reversals().add(share);
        });
        return result;
    }
}
