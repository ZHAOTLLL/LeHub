package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.UserRegisterDTO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @PostMapping("/register")
    public R<User> register(@Valid @RequestBody UserRegisterDTO dto) {
        User user = userService.register(dto);
        user.setPassword(null);
        return R.success(user);
    }

    @GetMapping("/{id}")
    public R<User> getUserById(@PathVariable Long id) {
        User user = userService.getUserById(id);
        if (user == null) {
            return R.fail("用户不存在");
        }
        user.setPassword(null);
        return R.success(user);
    }
}