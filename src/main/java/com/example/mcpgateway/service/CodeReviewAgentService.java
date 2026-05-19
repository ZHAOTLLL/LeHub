package com.example.mcpgateway.service;

import com.example.mcpgateway.entity.WorkProject;

import java.util.Map;

public interface CodeReviewAgentService {

    void reviewProject(WorkProject project);

    Map<String, Object> getReview(Long workId);

    Map<String, Object> rerunReview(Long workId);
}
