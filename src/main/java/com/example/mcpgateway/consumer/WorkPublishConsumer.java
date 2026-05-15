package com.example.mcpgateway.consumer;

import com.alibaba.fastjson2.JSON;
import com.example.mcpgateway.common.event.EventDeduplicator;
import com.example.mcpgateway.service.WorkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class WorkPublishConsumer {

    private static final String GROUP = "vibe-coding-work-publish";

    private final EventDeduplicator eventDeduplicator;
    private final WorkService workService;

    @KafkaListener(topics = "work-publish-topic", groupId = GROUP)
    public void handleWorkPublish(ConsumerRecord<String, String> record) {
        try {
            if (!eventDeduplicator.tryMarkProcessed(record.key(), GROUP)) {
                return;
            }
            Map<String, Object> payload = JSON.parseObject(record.value(), Map.class);
            Long workId = Long.parseLong(String.valueOf(payload.get("workId")));
            workService.syncPublishedWork(workId);
            log.info("收到作品发布事件，作品ID:{}", workId);
        } catch (Exception e) {
            log.error("处理作品发布事件失败", e);

        }
    }
}
