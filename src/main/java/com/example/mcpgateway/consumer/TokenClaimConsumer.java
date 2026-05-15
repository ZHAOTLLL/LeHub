package com.example.mcpgateway.consumer;

import com.alibaba.fastjson2.JSON;
import com.example.mcpgateway.common.event.EventDeduplicator;
import com.example.mcpgateway.dto.TokenClaimMessage;
import com.example.mcpgateway.service.TokenEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class TokenClaimConsumer {

    private static final String GROUP = "vibe-coding-token-order";

    private final EventDeduplicator eventDeduplicator;
    private final TokenEventService tokenEventService;

    @KafkaListener(topics = "token-claim-topic", groupId = GROUP)
    public void handle(ConsumerRecord<String, String> record) {
        String key = record.key() == null ? record.value() : record.key();
        if (!eventDeduplicator.tryMarkProcessed(key, GROUP)) {
            log.info("Token领取消息已处理，跳过 requestId={}", key);
            return;
        }
        TokenClaimMessage message = JSON.parseObject(record.value(), TokenClaimMessage.class);
        tokenEventService.confirmClaim(message);
    }
}
