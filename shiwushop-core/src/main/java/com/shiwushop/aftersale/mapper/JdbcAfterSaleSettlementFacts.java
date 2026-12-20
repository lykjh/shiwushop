package com.shiwushop.aftersale.mapper;

import com.shiwushop.trade.settlement.AfterSaleSettlementFacts;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class JdbcAfterSaleSettlementFacts implements AfterSaleSettlementFacts {
    /** 使用当前数据库连接执行 SQL 和映射结果。 */
    private final NamedParameterJdbcTemplate jdbc;

    @Override
    public Map<Long, List<Case>> casesByOrder(List<Long> orderIds) {
        if (orderIds.isEmpty())
            return Map.of();
        Map<Long, List<Case>> result = new HashMap<>();
        jdbc.query("""
                SELECT c.order_id,c.id,c.status,c.refund_amount,
                       COALESCE(SUM(IF(r.status='SUCCESS',r.amount,0)),0),
                       COALESCE(SUM(r.status IN ('PENDING','UNKNOWN')),0),
                       (SELECT COUNT(*) FROM after_sale_items ai WHERE ai.case_id=c.id)
                FROM after_sale_cases c LEFT JOIN refund_attempts r ON r.case_id=c.id
                WHERE c.order_id IN (:ids)
                GROUP BY c.order_id,c.id,c.status,c.refund_amount ORDER BY c.order_id,c.id
                """, Map.of("ids", orderIds), rs -> {
            var sale = new Case(rs.getLong(2), rs.getString(3), rs.getBigDecimal(4),
                    rs.getBigDecimal(5), rs.getInt(6), rs.getInt(7));
            result.computeIfAbsent(rs.getLong(1), id -> new ArrayList<>()).add(sale);
        });
        return result;
    }
}
