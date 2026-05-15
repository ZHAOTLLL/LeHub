package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("user_token_log")
public class UserTokenLog extends BaseEntity {
    private Long userId;
    private Integer changeAmount;
    private Integer balanceAfter;
    private String remark;
}
