package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.UserTokenVO;
import com.example.mcpgateway.service.TokenEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/users/me")
@RequiredArgsConstructor
public class UserTokenController {

    private final TokenEventService tokenEventService;

    @GetMapping("/tokens")
    public R<UserTokenVO> tokens(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                 @RequestHeader(value = "userId", required = false) Long headerUserId) {
        return R.success(tokenEventService.userTokens(resolveUserId(jwtUserId, headerUserId)));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
