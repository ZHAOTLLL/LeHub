package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("outbox_event")
public class OutboxEvent extends BaseEntity {
    private String eventType;
    private String aggregateType;
    private Long aggregateId;
    private String topic;
    private String eventKey;
    private String payload;
    private String status;
    private Integer retryCount;
    private String lastError;
}
