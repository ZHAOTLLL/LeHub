package com.example.mcpgateway.service.imply;

import com.example.mcpgateway.dto.AgentTaskCreateDTO;
import com.example.mcpgateway.dto.AiTextDTO;
import com.example.mcpgateway.dto.WorkQueryDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.service.AiService;
import com.example.mcpgateway.service.WorkService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class AiServiceImpl implements AiService {

    private static final String AGENT_TASK_PREFIX = "agent:task:";

    private final WorkService workService;
    private final RedisTemplate<String, Object> redisTemplate;

    @Override
    public Page<WorkVO> recommend(Long userId, String keyword) {
        WorkQueryDTO dto = new WorkQueryDTO();
        dto.setPage(1);
        dto.setSize(10);
        dto.setSort("hot");
        dto.setKeyword(keyword);
        return workService.listWorks(userId, dto);
    }

    @Override
    public List<String> tags(AiTextDTO dto) {
        String text = ((dto.getTitle() == null ? "" : dto.getTitle()) + " " + (dto.getContent() == null ? "" : dto.getContent())).toLowerCase();
        Set<String> tags = new LinkedHashSet<>();
        addIf(text, tags, "redis", "Redis");
        addIf(text, tags, "kafka", "Kafka");
        addIf(text, tags, "spring", "Spring Boot");
        addIf(text, tags, "elasticsearch", "Elasticsearch");
        addIf(text, tags, "es", "Elasticsearch");
        addIf(text, tags, "agent", "AI Agent");
        addIf(text, tags, "token", "Token 秒杀");
        addIf(text, tags, "minio", "MinIO");
        addIf(text, tags, "搜索", "搜索");
        addIf(text, tags, "前端", "前端");
        addIf(text, tags, "监控", "监控");
        if (tags.isEmpty()) {
            tags.add("作品系统");
            tags.add("学习笔记");
        }
        return new ArrayList<>(tags).subList(0, Math.min(tags.size(), 5));
    }

    @Override
    public Map<String, Object> summary(AiTextDTO dto) {
        String content = dto.getContent() == null ? "" : dto.getContent().trim();
        String summary = content.length() <= 80 ? content : content.substring(0, 80) + "...";
        if (summary.isBlank()) {
            summary = dto.getTitle() == null ? "暂无可摘要内容" : dto.getTitle();
        }
        return Map.of("summary", summary, "algorithm", "规则截断摘要，后续可替换为大模型接口");
    }

    @Override
    public Map<String, Object> createAgentTask(Long userId, AgentTaskCreateDTO dto) {
        String taskId = UUID.randomUUID().toString();
        Map<String, Object> task = Map.of(
                "id", taskId,
                "userId", userId,
                "title", dto.getTitle() == null ? "未命名任务" : dto.getTitle(),
                "instruction", dto.getInstruction() == null ? "" : dto.getInstruction(),
                "type", dto.getType() == null ? "general" : dto.getType(),
                "status", "COMPLETED",
                "result", "本地规则 Agent 已创建任务，可后续接入真实执行器。",
                "createdAt", LocalDateTime.now().toString()
        );
        redisTemplate.opsForValue().set(AGENT_TASK_PREFIX + taskId, task, 1, TimeUnit.DAYS);
        return task;
    }

    @Override
    public Map<String, Object> getAgentTask(String taskId) {
        Object task = redisTemplate.opsForValue().get(AGENT_TASK_PREFIX + taskId);
        if (task instanceof Map<?, ?> map) {
            return Map.of("task", map);
        }
        return Map.of("id", taskId, "status", "NOT_FOUND");
    }

    private void addIf(String text, Set<String> tags, String keyword, String tag) {
        if (text.contains(keyword)) {
            tags.add(tag);
        }
    }
}
