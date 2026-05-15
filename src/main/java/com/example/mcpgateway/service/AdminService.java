package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.WorkVO;

import java.util.List;
import java.util.Map;

public interface AdminService {
    Map<String, Object> overview();
    Map<String, Object> trafficMetrics();
    Map<String, Object> actuatorMetrics();
    Map<String, Object> kafkaMetrics();
    Map<String, Object> redisMetrics();
    Map<String, Object> mysqlMetrics();
    List<Map<String, Object>> projectRuntimes();
    List<WorkVO> pendingWorks();
    WorkVO approveWork(Long workId);
    WorkVO rejectWork(Long workId);
    List<Map<String, Object>> logs();
}
