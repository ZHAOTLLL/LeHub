package com.example.mcpgateway.dto;

import com.example.mcpgateway.entity.UserTokenLog;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class UserTokenVO {
    private Long userId;
    private Integer balance;
    private List<UserTokenLog> logs;
}
