package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("work_comment")
public class WorkComment extends BaseEntity {
    private Long workId;
    private Long userId;
    private String username;
    private String nickname;
    private String avatar;
    private String content;
}
