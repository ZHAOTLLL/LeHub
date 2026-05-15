package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.TokenEventVO;
import com.example.mcpgateway.entity.TokenOrder;
import com.example.mcpgateway.service.TokenEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/token-events")
@RequiredArgsConstructor
public class TokenEventController {

    private final TokenEventService tokenEventService;

    @GetMapping("/current")
    public R<TokenEventVO> current(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                   @RequestHeader(value = "userId", required = false) Long headerUserId) {
        return R.success(tokenEventService.current(resolveUserId(jwtUserId, headerUserId)));
    }

    @PostMapping("/{id}/claim")
    public R<TokenOrder> claim(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                               @RequestHeader(value = "userId", required = false) Long headerUserId,
                               @PathVariable Long id) {
        return R.success(tokenEventService.claim(resolveUserId(jwtUserId, headerUserId), id));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
