package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.AgentTaskCreateDTO;
import com.example.mcpgateway.dto.AiTextDTO;
import com.example.mcpgateway.dto.WorkVO;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.Map;

public interface AiService {
    Page<WorkVO> recommend(Long userId, String keyword);
    List<String> tags(AiTextDTO dto);
    Map<String, Object> summary(AiTextDTO dto);
    Map<String, Object> createAgentTask(Long userId, AgentTaskCreateDTO dto);
    Map<String, Object> getAgentTask(String taskId);
}
