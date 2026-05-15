package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.AiTextDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.service.AiService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiService aiService;

    @PostMapping("/recommend")
    public R<Page<WorkVO>> recommend(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                     @RequestHeader(value = "userId", required = false) Long headerUserId,
                                     @RequestParam(required = false) String keyword) {
        return R.success(aiService.recommend(resolveUserId(jwtUserId, headerUserId), keyword));
    }

    @PostMapping("/tags")
    public R<List<String>> tags(@RequestBody AiTextDTO dto) {
        return R.success(aiService.tags(dto));
    }

    @PostMapping("/summary")
    public R<Map<String, Object>> summary(@RequestBody AiTextDTO dto) {
        return R.success(aiService.summary(dto));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
