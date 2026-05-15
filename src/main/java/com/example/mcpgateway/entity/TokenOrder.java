package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("token_order")
public class TokenOrder extends BaseEntity  {
    private Long eventId;
    private Long userId;
    private String orderNo;
    private String requestId;
    private Integer tokenAmount;
    private String status;
}
