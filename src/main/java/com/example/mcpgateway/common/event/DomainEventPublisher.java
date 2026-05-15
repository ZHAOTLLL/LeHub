package com.example.mcpgateway.common.event;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.entity.OutboxEvent;
import com.example.mcpgateway.mapper.OutboxEventMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class DomainEventPublisher {

    private final OutboxEventMapper outboxEventMapper;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Value("${app.kafka.enabled:false}")
    private boolean kafkaEnabled;

    public void saveOutbox(String eventType, String aggregateType, Long aggregateId, String topic, String eventKey, Object payload) {
        OutboxEvent event = new OutboxEvent();
        event.setEventType(eventType);
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setTopic(topic);
        event.setEventKey(eventKey);
        event.setPayload(JSON.toJSONString(payload));
        event.setStatus(kafkaEnabled ? "NEW" : "SENT");
        event.setRetryCount(0);
        outboxEventMapper.insert(event);
        if (kafkaEnabled) {
            publishPendingAsync();
        }
    }

    @Async("taskExecutor")
    public void publishPendingAsync() {
        if (!kafkaEnabled) {
            return;
        }
        List<OutboxEvent> pending = outboxEventMapper.selectList(new LambdaQueryWrapper<OutboxEvent>()
                .eq(OutboxEvent::getDeleted, 0)
                .in(OutboxEvent::getStatus, List.of("NEW", "FAILED"))
                .orderByAsc(OutboxEvent::getCreateTime)
                .last("LIMIT 50"));
        for (OutboxEvent event : pending) {
            try {
                kafkaTemplate.send(event.getTopic(), event.getEventKey(), event.getPayload()).get();
                event.setStatus("SENT");
                event.setLastError(null);
                outboxEventMapper.updateById(event);
            } catch (Exception e) {
                event.setStatus("FAILED");
                event.setRetryCount((event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1);
                event.setLastError(e.getMessage());
                outboxEventMapper.updateById(event);
                log.warn("发送Outbox事件失败 eventKey={}", event.getEventKey(), e);
            }
        }
    }
}
