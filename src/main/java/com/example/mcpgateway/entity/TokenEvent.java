package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("token_event")
public class TokenEvent extends BaseEntity {
    private String name;
    private String description;
    private Integer totalStock;
    private Integer remainingStock;
    private Integer tokenAmount;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer status;
}
