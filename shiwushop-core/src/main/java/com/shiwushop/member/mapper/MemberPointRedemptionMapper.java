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
     * @param debtId 产生该抵扣的欠额分配 ID
     * @param units 账本中记录的积分最小单位数
     * @param repaidUnits 已归还的积分最小单位数
     * @param reversedUnits 已冲回的积分最小单位数
     */
    record DebtOffset(Long id, Long lotId, Long debtId, long units, long repaidUnits, long reversedUnits) {
        public long available() {
            return units - repaidUnits - reversedUnits;
        }
    }

    record Allocation(long lotId, Long originalId, String kind, int ordinal, long units) {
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

    String DEBTS = """
            SELECT d.id,d.lot_id,d.original_allocation_id original_id,d.units,
              COALESCE((SELECT SUM(o.units) FROM member_point_allocations o
                WHERE o.original_allocation_id=d.id AND o.allocation_kind='DEBT_OFFSET'),0)
              - COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                JOIN member_point_allocations o ON o.id=r.original_allocation_id
                WHERE o.original_allocation_id=d.id AND o.allocation_kind='DEBT_OFFSET'
                  AND r.allocation_kind='REVERSE'),0) offset_units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=d.id AND r.allocation_kind='DEBT_REPAY'),0) repaid_units
            FROM member_point_allocations d
            """;

    /** 只读取这批原消费对应的欠额，保留分配 ID 顺序。 */
    @Select("<script>" + DEBTS + """
            WHERE d.allocation_kind='DEBT_CREATE' AND d.original_allocation_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY d.id
            </script>
            """)
    List<DebtSource> debtSources(@Param("ids") List<Long> spendIds);

    @Select(DEBTS + """
            JOIN member_point_entries e ON e.id=d.entry_id
            WHERE e.user_id=#{userId} AND d.allocation_kind='DEBT_CREATE' ORDER BY d.id
            """)
    List<DebtSource> accountDebts(long userId);

    String OFFSETS = """
            SELECT o.id,o.lot_id,o.original_allocation_id debt_id,o.units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=o.id AND r.allocation_kind='DEBT_REPAY'),0) repaid_units,
              COALESCE((SELECT SUM(r.units) FROM member_point_allocations r
                WHERE r.original_allocation_id=o.id AND r.allocation_kind='REVERSE'),0) reversed_units
            FROM member_point_allocations o
            """;

    @Select("<script>" + OFFSETS + """
            WHERE o.allocation_kind='DEBT_OFFSET' AND o.original_allocation_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY o.id
            </script>
            """)
    List<DebtOffset> debtOffsets(@Param("ids") List<Long> debtIds);

    @Select(OFFSETS + """
            WHERE o.lot_id=#{lotId}
              AND o.allocation_kind='DEBT_OFFSET' AND o.original_allocation_id IS NOT NULL ORDER BY o.id
            """)
    List<DebtOffset> lotDebtOffsets(long lotId);

    @Select("""
            <script>
            SELECT * FROM member_point_lots WHERE user_id=#{userId} AND id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<MemberPointLot> lockLots(@Param("userId") long userId, @Param("ids") List<Long> ids);

    /** 仅写回同一账户下已加锁的积分批次，不改变发行量、冻结量或有效期。 */
    @Update("""
            <script>
            UPDATE member_point_lots l JOIN (
              <foreach collection="lots" item="lot" separator=" UNION ALL ">
                SELECT #{lot.id} id, #{lot.availableUnits} available_units, #{lot.spentUnits} spent_units,
                       #{lot.reversedUnits} reversed_units, #{lot.expiredUnits} expired_units,
                       #{lot.debtOffsetUnits} debt_offset_units, #{lot.status} status
              </foreach>
            ) v ON v.id=l.id SET l.available_units=v.available_units, l.spent_units=v.spent_units,
              l.reversed_units=v.reversed_units, l.expired_units=v.expired_units,
              l.debt_offset_units=v.debt_offset_units, l.status=v.status
            WHERE l.user_id=#{userId}
            </script>
            """)
    int updateLots(@Param("userId") long userId, @Param("lots") List<MemberPointLot> lots);

    @Insert("""
            <script>
            INSERT INTO member_point_allocations(entry_id,lot_id,original_allocation_id,allocation_kind,allocation_ordinal,units)
            VALUES <foreach collection="rows" item="r" separator=",">
              (#{entryId},#{r.lotId},#{r.originalId},#{r.kind},#{r.ordinal},#{r.units})
            </foreach>
            </script>
            """)
    int insertAllocations(@Param("entryId") long entryId, @Param("rows") List<Allocation> rows);

    /** 汇总指定积分流水已登记的返还量。 */
    @Select("""
            SELECT COALESCE(SUM(units),0) FROM member_point_allocations
            WHERE entry_id=#{entryId} AND allocation_kind='RETURN'
            """)
    long returnedUnits(long entryId);
}
