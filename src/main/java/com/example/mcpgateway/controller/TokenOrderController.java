package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.entity.TokenOrder;
import com.example.mcpgateway.service.TokenEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/token-orders")
@RequiredArgsConstructor
public class TokenOrderController {

    private final TokenEventService tokenEventService;

    @GetMapping("/{id}")
    public R<TokenOrder> order(@PathVariable Long id) {
        return R.success(tokenEventService.order(id));
    }
}
