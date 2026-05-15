package com.example.mcpgateway.dto;

import com.example.mcpgateway.entity.User;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class AuthLoginVO {
    private String token;
    private User user;
}
