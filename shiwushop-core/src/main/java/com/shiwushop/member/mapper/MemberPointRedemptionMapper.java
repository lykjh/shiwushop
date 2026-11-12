package com.shiwushop.member.mapper;

import com.shiwushop.member.model.MemberPointLot;
import org.apache.ibatis.annotations.*;

import java.util.List;

/** 保存并追溯积分消费、返还、欠额和抵扣之间的分摊关系。 */
public interface MemberPointRedemptionMapper {
    /**
     * @param id 积分兑换 ID
     * @param lotId 会员积分来源批次 ID
     * @param units 账本中记录的积分最小单位数
     * @param returnedUnits 已返还的积分最小单位数
     */
    record SpendAllocation(Long id, Long lotId, long units, long returnedUnits) {
    }

    /**
     * @param id 积分兑换 ID
     * @param lotId 会员积分来源批次 ID
     * @param originalId 当前变更引用的原记录 ID
     * @param units 账本中记录的积分最小单位数
     * @param offsetUnits 用于抵扣欠额的积分最小单位数
     * @param repaidUnits 已归还的积分最小单位数
     */
    record DebtSource(Long id, Long lotId, Long originalId, long units, long offsetUnits, long repaidUnits) {
    }

    /**
     * @param id 积分兑换 ID
     * @param lotId 会员积分来源批次 ID
     * @param units 账本中记录的积分最小单位数
     * @param repaidUnits 已归还的积分最小单位数
     * @param reversedUnits 已冲回的积分最小单位数
     */
    record DebtOffset(Long id, Long lotId, long units, long repaidUnits, long reversedUnits) {
    }

    /** 按积分流水来源键读取原消费分摊及已返还量。 */
    @Select("""
            SELECT a.id,a.lot_id,a.units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=a.id AND r.allocation_kind='RETURN'),0) returned_units
            FROM member_point_allocations a JOIN member_point_entries e ON e.id=a.entry_id
            WHERE e.operation_key=#{sourceKey} AND a.allocation_kind='SPEND'
            ORDER BY a.id
            """)
    List<SpendAllocation> spendAllocations(String sourceKey);

    /** 读取指定积分批次的消费分摊及已返还量。 */
    @Select("""
            SELECT a.id,a.lot_id,a.units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=a.id AND r.allocation_kind='RETURN'),0) returned_units
            FROM member_point_allocations a WHERE a.lot_id=#{lotId} AND a.allocation_kind='SPEND'
            ORDER BY a.id
            """)
    List<SpendAllocation> lotSpends(long lotId);

    /** 查询指定消费分摊产生的积分欠额及已抵扣量。 */
    @Select("""
            SELECT d.id,d.lot_id,d.original_allocation_id original_id,d.units,
              COALESCE((SELECT SUM(o.units) FROM member_point_allocations o
                WHERE o.original_allocation_id=d.id AND o.allocation_kind='DEBT_OFFSET'),0)
              - COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                JOIN member_point_allocations o ON o.id=r.original_allocation_id
                WHERE o.original_allocation_id=d.id AND o.allocation_kind='DEBT_OFFSET'
                  AND r.allocation_kind='REVERSE'),0) offset_units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=d.id AND r.allocation_kind='DEBT_REPAY'),0) repaid_units
            FROM member_point_allocations d WHERE d.original_allocation_id=#{spendId}
              AND d.allocation_kind='DEBT_CREATE' ORDER BY d.id
            """)
    List<DebtSource> debtSources(long spendId);

    /** 查询用户账户中的积分欠额及相关抵扣数据。 */
    @Select("""
            SELECT d.id,d.lot_id,d.original_allocation_id original_id,d.units,
              COALESCE((SELECT SUM(o.units) FROM member_point_allocations o
                WHERE o.original_allocation_id=d.id AND o.allocation_kind='DEBT_OFFSET'),0)
              - COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                JOIN member_point_allocations o ON o.id=r.original_allocation_id
                WHERE o.original_allocation_id=d.id AND o.allocation_kind='DEBT_OFFSET'
                  AND r.allocation_kind='REVERSE'),0) offset_units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=d.id AND r.allocation_kind='DEBT_REPAY'),0) repaid_units
            FROM member_point_allocations d JOIN member_point_entries e ON e.id=d.entry_id
            WHERE e.user_id=#{userId} AND d.allocation_kind='DEBT_CREATE' ORDER BY d.id
            """)
    List<DebtSource> accountDebts(long userId);

    /** 读取指定欠额的抵扣分摊及已返还量。 */
    @Select("""
            SELECT o.id,o.lot_id,o.units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=o.id AND r.allocation_kind='DEBT_REPAY'),0) repaid_units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=o.id AND r.allocation_kind='REVERSE'),0) reversed_units
            FROM member_point_allocations o WHERE o.original_allocation_id=#{debtId}
              AND o.allocation_kind='DEBT_OFFSET' ORDER BY o.id
            """)
    List<DebtOffset> debtOffsets(long debtId);

    /** 读取指定批次产生的欠额抵扣及已返还量。 */
    @Select("""
            SELECT o.id,o.lot_id,o.units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=o.id AND r.allocation_kind='DEBT_REPAY'),0) repaid_units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=o.id AND r.allocation_kind='REVERSE'),0) reversed_units
            FROM member_point_allocations o WHERE o.lot_id=#{lotId}
              AND o.allocation_kind='DEBT_OFFSET' AND o.original_allocation_id IS NOT NULL ORDER BY o.id
            """)
    List<DebtOffset> lotDebtOffsets(long lotId);

    /** 按 ID 加锁读取积分批次。 */
    @Select("SELECT * FROM member_point_lots WHERE id=#{id} FOR UPDATE")
    MemberPointLot lockLot(long id);

    /** 保存积分分摊及其引用的原分摊、序号和数量。 */
    @Insert("""
            INSERT INTO member_point_allocations(entry_id,lot_id,original_allocation_id,allocation_kind,allocation_ordinal,units)
            VALUES(#{entryId},#{lotId},#{originalId},#{kind},#{ordinal},#{units})
            """)
    void allocateLinked(@Param("entryId") long entryId, @Param("lotId") long lotId,
                        @Param("originalId") long originalId, @Param("kind") String kind,
                        @Param("ordinal") int ordinal, @Param("units") long units);

    /** 汇总指定积分流水已登记的返还量。 */
    @Select("""
            SELECT COALESCE(SUM(units),0) FROM member_point_allocations
            WHERE entry_id=#{entryId} AND allocation_kind='RETURN'
            """)
    long returnedUnits(long entryId);
}
