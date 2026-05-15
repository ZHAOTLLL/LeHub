package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.AgentTaskCreateDTO;
import com.example.mcpgateway.service.AiService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/agents/tasks")
@RequiredArgsConstructor
public class AgentTaskController {

    private final AiService aiService;

    @PostMapping
    public R<Map<String, Object>> create(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                         @RequestHeader(value = "userId", required = false) Long headerUserId,
                                         @RequestBody AgentTaskCreateDTO dto) {
        return R.success(aiService.createAgentTask(resolveUserId(jwtUserId, headerUserId), dto));
    }

    @GetMapping("/{id}")
    public R<Map<String, Object>> get(@PathVariable String id) {
        return R.success(aiService.getAgentTask(id));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
