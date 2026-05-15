package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("user")
public class User extends BaseEntity {
    private String username;
    private String nickname;
    private String password;
    private String avatar;
    private String bio;
    private String email;
    private String phone;
    private Integer followCount;
    private Integer fansCount;
    private Integer workCount;
    private Integer status;
}