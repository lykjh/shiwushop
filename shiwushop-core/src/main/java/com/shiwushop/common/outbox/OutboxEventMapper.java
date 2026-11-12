package com.shiwushop.common.outbox;

import org.apache.ibatis.annotations.Param;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 保存物流与搜索的待投递事件、认领租约和处理进度。 */
public interface OutboxEventMapper {
    /** 登记指定运单的自动收货事件及首次尝试时间。 */
    int insertShipmentAutoConfirm(@Param("shipmentId") Long shipmentId,
                                  @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

    /** 写入指定商品的搜索刷新事件。 */
    int insertSearchProductRefresh(@Param("productId") Long productId);

    /** 写入指定店铺关联商品的搜索刷新事件。 */
    int insertSearchShopRefresh(@Param("shopId") Long shopId);

    /** 写入指定品牌关联商品的搜索刷新事件。 */
    int insertSearchBrandRefresh(@Param("brandId") Long brandId);

    /** 写入指定分类关联商品的搜索刷新事件。 */
    int insertSearchCategoryRefresh(@Param("categoryId") Long categoryId);

    /** 按可投递条件分批查询物流事件。 */
    List<ShipmentConfirmEvent> selectPendingShipmentEvents(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 计算当前最老待投递物流事件的等待秒数。 */
    Long oldestShipmentPendingSeconds(@Param("now") LocalDateTime now);

    /** 统计自动收货时间超出未来 23 小时投递窗口的待处理物流事件。 */
    long futureShipmentCount(@Param("now") LocalDateTime now);

    /** 统计当前已符合投递时间条件的物流事件。 */
    long eligibleShipmentCount(@Param("now") LocalDateTime now);

    /** 按认领令牌释放本次物流处理，并推迟下次尝试时间。 */
    int deferShipmentEvent(@Param("eventId") Long eventId, @Param("token") String token,
                           @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

    /** 按事件 ID 读取物流事件记录。 */
    ShipmentConfirmEvent selectShipmentEvent(@Param("eventId") Long eventId);

    /** 为待处理的物流事件登记认领令牌和租约。 */
    int claimShipmentEvent(@Param("eventId") Long eventId, @Param("token") String token,
                           @Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    /** 仅在认领令牌匹配时记录已投递及投递时间。 */
    int markPublished(@Param("eventId") Long eventId, @Param("token") String token, @Param("now") LocalDateTime now);

    /** 按认领令牌更新事件重试状态和下次尝试时间。 */
    int markRetry(@Param("eventId") Long eventId, @Param("token") String token,
                  @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

    /** 按认领令牌将处理失败的事件标记为终止重试。 */
    int markDead(@Param("eventId") Long eventId, @Param("token") String token);

    /** 选取当前可处理的下一条搜索事件。 */
    SearchEvent selectPendingSearchEvent(@Param("now") LocalDateTime now);

    /** 为可处理的搜索事件登记认领令牌和租约。 */
    int claimSearchEvent(@Param("eventId") Long eventId, @Param("token") String token,
                         @Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    /** 按认领令牌保存搜索刷新处理到的最后一个商品 ID。 */
    int checkpointSearchEvent(@Param("eventId") Long eventId, @Param("token") String token,
                              @Param("lastProductId") Long lastProductId);

    /** 查询搜索刷新事件的积压统计。 */
    SearchBacklog selectSearchBacklog();

    @Data
    class SearchEvent {
        /** 搜索刷新 Outbox 事件 ID。 */
        private Long id;
        /** Outbox 事件类型。 */
        private String eventType;
        /** 待刷新业务聚合的类型。 */
        private String aggregateType;
        /** 待刷新的业务聚合 ID，与 aggregateType 配合定位。 */
        private Long aggregateId;
        /** 批量刷新最近完成的商品 ID 检查点。 */
        private Long lastProductId;
        /** 该事件已尝试发布的次数。 */
        private int attempts;
    }

    @Data
    class SearchBacklog {
        /** 当前待处理的搜索事件数。 */
        private long pending;
        /** 当前进入人工处理的搜索死信事件数。 */
        private long dead;
        /** 最早待处理搜索事件已等待的秒数。 */
        private Long oldestPendingSeconds;
    }

    @Data
    class ShipmentConfirmEvent {
        /** 自动收货 Outbox 事件 ID，重试保留原 ID。 */
        private Long id;
        /** 关联发货包裹 ID。 */
        private Long shipmentId;
        /** 该事件已尝试发布的次数。 */
        private int attempts;
    }
}
