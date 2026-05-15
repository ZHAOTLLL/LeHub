package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("processed_event")
public class ProcessedEvent extends BaseEntity {
    private String eventKey;
    private String consumerGroup;
}
