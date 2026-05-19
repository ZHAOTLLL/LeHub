package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.CodeSearchResultVO;
import com.example.mcpgateway.entity.WorkProject;

import java.util.List;

public interface CodeReviewIndexService {

    void indexProject(WorkProject project);

    List<CodeSearchResultVO> search(Long workId, String query, int size);
}
