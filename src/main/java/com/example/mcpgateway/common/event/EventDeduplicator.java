package com.example.mcpgateway.common.event;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.entity.ProcessedEvent;
import com.example.mcpgateway.mapper.ProcessedEventMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class EventDeduplicator {

    private final ProcessedEventMapper processedEventMapper;

    public boolean tryMarkProcessed(String eventKey, String consumerGroup) {
        ProcessedEvent existing = processedEventMapper.selectOne(new LambdaQueryWrapper<ProcessedEvent>()
                .eq(ProcessedEvent::getEventKey, eventKey)
                .eq(ProcessedEvent::getConsumerGroup, consumerGroup)
                .eq(ProcessedEvent::getDeleted, 0)
                .last("LIMIT 1"));
        if (existing != null) {
            return false;
        }
        ProcessedEvent event = new ProcessedEvent();
        event.setEventKey(eventKey);
        event.setConsumerGroup(consumerGroup);
        try {
            processedEventMapper.insert(event);
            return true;
        } catch (DuplicateKeyException ignore) {
            return false;
        }
    }
}
