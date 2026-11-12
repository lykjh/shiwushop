package com.shiwushop.product.search;

import com.shiwushop.common.outbox.OutboxEventMapper;
import lombok.extern.slf4j.Slf4j;
import com.shiwushop.common.BusinessException;
import org.springframework.dao.DataAccessException;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class SearchOutboxWorker {
    /** 搜索刷新事件每批扫描的受影响商品数量上限。 */
    private static final int BATCH = 200;
    /** 保存物流与搜索的待投递事件、认领租约和处理进度。 */
    private final OutboxEventMapper outbox;
    /** 从数据库读取供商品搜索索引同步的内容。 */
    private final SearchIndexSource source;
    /** 调用 OpenSearch 查询、写入和维护搜索索引。 */
    private final SearchGateway search;
    /** 将业务对象与 JSON 相互转换。 */
    private final ObjectMapper json;
    /** 提供业务逻辑使用的当前时间。 */
    private final Clock clock;
    /** 是否启用搜索发件箱消费和索引同步，默认关闭。 */
    private final boolean enabled;

    /** 注入搜索事件、数据库当前状态和搜索网关；开关决定定时消费者是否执行。 */
    public SearchOutboxWorker(OutboxEventMapper outbox, SearchIndexSource source,
                              SearchGateway search, ObjectMapper json, Clock clock,
                              @Value("${shop.search.worker-enabled:false}") boolean enabled) {
        this.outbox = outbox;
        this.source = source;
        this.search = search;
        this.json = json;
        this.clock = clock;
        this.enabled = enabled;
    }

    /**
     * 定时领取一条待处理搜索事件。数据库租约避免多实例重复推进同一事件；
     * 失败时退避重试，达到上限后标记为死信供运维排查。
     */
    @Scheduled(initialDelayString = "${shop.search.worker-scan-delay-ms:2000}",
            fixedDelayString = "${shop.search.worker-scan-delay-ms:2000}", scheduler = "searchTaskScheduler")
    public void processNext() {
        if (!enabled)
            return;
        LocalDateTime now = LocalDateTime.now(clock);
        OutboxEventMapper.SearchEvent event = outbox.selectPendingSearchEvent(now);
        if (event == null)
            return;
        String token = UUID.randomUUID().toString();
        // Search bulk is idempotent by document ID; the DB lease prevents concurrent fanout checkpoints.
        if (outbox.claimSearchEvent(event.getId(), token, now, now.plusSeconds(60)) != 1)
            return;
        try (MDC.MDCCloseable ignored = MDC.putCloseable("eventId", event.getId().toString())) {
            try {
                process(event, token);
            } catch (BusinessException | DataAccessException failure) {
                log.warn("搜索索引事件处理失败，eventId={}", event.getId(), failure);
                if (failure instanceof BusinessException business && business.getCode() == 400
                        || event.getAttempts() >= 9)
                    outbox.markDead(event.getId(), token);
                else {
                    long delay = Math.min(300, 1L << Math.min(event.getAttempts() + 1, 8));
                    outbox.markRetry(event.getId(), token, LocalDateTime.now(clock).plusSeconds(delay));
                }
            }
        }
    }

    /**
     * 校验事件类型，分批找受影响商品并从数据库生成最新文档。
     * 写入搜索索引后再保存游标检查点或标记完成，保证失败后可以重试。
     */
    private void process(OutboxEventMapper.SearchEvent event, String token) {
        String type = event.getEventType();
        String expectedAggregate = switch (type) {
            case "SEARCH_PRODUCT_REFRESH" -> "PRODUCT";
            case "SEARCH_SHOP_REFRESH" -> "SHOP";
            case "SEARCH_BRAND_REFRESH" -> "BRAND";
            case "SEARCH_CATEGORY_REFRESH" -> "CATEGORY";
            default -> throw new BusinessException(400, "Unknown search event: " + type);
        };
        if (!expectedAggregate.equals(event.getAggregateType()))
            throw new BusinessException(400, "Search event aggregate type does not match");
        long afterId = event.getLastProductId() == null ? 0 : event.getLastProductId();
        List<Long> ids = source.affectedProductIds(type, event.getAggregateId(), afterId, BATCH);
        List<Action> actions = new ArrayList<>();
        if (afterId == 0 && (type.equals("SEARCH_SHOP_REFRESH") || type.equals("SEARCH_BRAND_REFRESH"))) {
            String index = type.equals("SEARCH_SHOP_REFRESH") ? "shiwushop-shops-v1" : "shiwushop-brands-v1";
            actions.add(new Action(index, event.getAggregateId(),
                    source.lookupDocument(type, event.getAggregateId())));
        }
        Map<Long, Map<String, Object>> documents = source.productDocuments(ids);
        for (long id : ids)
            actions.add(new Action("shiwushop-products-v2", id, documents.get(id)));
        write(actions);
        if (ids.size() == BATCH)
            outbox.checkpointSearchEvent(event.getId(), token, ids.getLast());
        else {
            if (outbox.markPublished(event.getId(), token, LocalDateTime.now(clock)) == 1)
                log.info("search_event outcome=published eventId={} type={} indexed={}",
                        event.getId(), type, actions.size());
        }
    }

    /** 把文档变化编码成批量索引请求，逐项检查搜索服务的写入结果。 */
    private void write(List<Action> actions) {
        if (actions.isEmpty())
            return;
        StringBuilder ndjson = new StringBuilder();
        for (Action action : actions) {
            String operation = action.document() == null ? "delete" : "index";
            ndjson.append(json.writeValueAsString(Map.of(operation,
                    Map.of("_index", action.index(), "_id", action.id())))).append('\n');
            if (action.document() != null)
                ndjson.append(json.writeValueAsString(action.document())).append('\n');
        }
        JsonNode items = search.bulk(ndjson.toString()).path("items");
        if (!items.isArray() || items.size() != actions.size())
            throw new BusinessException(503, "搜索批量响应数量错误");
        for (int i = 0; i < actions.size(); i++) {
            String operation = actions.get(i).document() == null ? "delete" : "index";
            int status = items.get(i).path(operation).path("status").asInt();
            if (status != 200 && status != (operation.equals("index") ? 201 : 404))
                throw new BusinessException(503, "搜索批量操作失败，status=" + status);
        }
    }

    /** 定时记录待处理、死信和最老事件积压时长，供搜索索引运维监控。 */
    @Scheduled(initialDelay = 60000, fixedDelay = 60000, scheduler = "searchTaskScheduler")
    public void reportBacklog() {
        OutboxEventMapper.SearchBacklog backlog = outbox.selectSearchBacklog();
        log.info("搜索事件积压 pending={} dead={} oldestPendingSeconds={}",
                backlog.getPending(), backlog.getDead(), backlog.getOldestPendingSeconds());
    }

    /** 一项批量搜索写入；document 为空表示从索引删除该 ID。
     * @param index 搜索索引名称或当前数据项的位置
     * @param id 商品搜索 ID
     * @param document 申请或审核关联的证照
     */
    private record Action(String index, long id, Map<String, Object> document) {
    }
}
