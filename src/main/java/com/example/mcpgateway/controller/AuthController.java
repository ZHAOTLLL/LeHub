package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.AuthLoginDTO;
import com.example.mcpgateway.dto.AuthLoginVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public R<AuthLoginVO> login(@Valid @RequestBody AuthLoginDTO dto) {
        return R.success(authService.login(dto));
    }

    @PostMapping("/logout")
    public R<Void> logout(@RequestHeader(value = "Authorization", required = false) String token) {
        authService.logout(token);
        return R.success(null);
    }

    @GetMapping("/me")
    public R<User> me(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                      @RequestHeader(value = "userId", required = false) Long headerUserId) {
        return R.success(authService.me(resolveUserId(jwtUserId, headerUserId)));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
