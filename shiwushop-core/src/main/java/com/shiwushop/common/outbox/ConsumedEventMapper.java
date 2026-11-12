package com.shiwushop.common.outbox;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** 保存消息消费标记，供消费者识别已经处理的事件。 */
public interface ConsumedEventMapper {
    /** 按消费者与事件 ID 写入消费标记，重复记录由唯一约束拦截。 */
    @Insert("INSERT IGNORE INTO consumed_events (consumer_name, event_id, consumed_at) VALUES (#{consumer}, #{eventId}, #{now})")
    int insertOnce(@Param("consumer") String consumer, @Param("eventId") Long eventId,
                   @Param("now") LocalDateTime now);
}
