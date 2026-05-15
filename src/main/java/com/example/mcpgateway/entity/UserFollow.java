package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("user_follow")
public class UserFollow extends BaseEntity {
    private Long userId;
    private Long followUserId;
}
