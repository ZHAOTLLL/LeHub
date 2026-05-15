package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.UserRegisterDTO;
import com.example.mcpgateway.entity.User;

public interface UserService {
    User register(UserRegisterDTO dto);
    User getUserById(Long id);
}