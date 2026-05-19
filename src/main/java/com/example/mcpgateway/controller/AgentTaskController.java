package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.AgentTaskCreateDTO;
import com.example.mcpgateway.service.AiService;
import com.example.mcpgateway.service.CodeReviewAgentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/agents/tasks")
@RequiredArgsConstructor
public class AgentTaskController {

    private final AiService aiService;
    private final CodeReviewAgentService codeReviewAgentService;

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

    @GetMapping("/code-review/{workId}")
    public R<Map<String, Object>> codeReview(@PathVariable Long workId) {
        return R.success(codeReviewAgentService.getReview(workId));
    }

    @PostMapping("/code-review/{workId}/rerun")
    public R<Map<String, Object>> rerunCodeReview(@PathVariable Long workId) {
        return R.success(codeReviewAgentService.rerunReview(workId));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
