package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.AuthLoginDTO;
import com.example.mcpgateway.dto.AuthLoginVO;
import com.example.mcpgateway.entity.User;

public interface AuthService {
    AuthLoginVO login(AuthLoginDTO dto);
    void logout(String token);
    User me(Long userId);
}
