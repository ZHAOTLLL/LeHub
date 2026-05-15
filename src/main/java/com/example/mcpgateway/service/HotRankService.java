package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.WorkVO;

import java.util.List;

public interface HotRankService {
    void syncWork(Long workId);
    void removeWork(Long workId);
    List<WorkVO> topWorks(Long userId, int page, int size);
}
