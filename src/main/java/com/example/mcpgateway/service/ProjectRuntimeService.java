package com.example.mcpgateway.service;

import com.example.mcpgateway.entity.WorkProject;

import java.util.List;
import java.util.Map;

public interface ProjectRuntimeService {
    void prewarmSeedProjects();

    Map<String, Object> start(Long workId);

    Map<String, Object> stop(Long workId);

    Map<String, Object> status(Long workId);

    Map<String, Object> runtimeUrl(Long workId);

    List<Map<String, Object>> listRuntimes();

    String resolvePreviewUrl(WorkProject project);
}
