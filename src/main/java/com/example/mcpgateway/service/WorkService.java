package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.WorkPublishDTO;
import com.example.mcpgateway.dto.WorkQueryDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.Work;
import org.springframework.data.domain.Page;

public interface WorkService {
    Work publish(Long userId, WorkPublishDTO dto);
    void syncPublishedWork(Long workId);
    WorkVO getWorkById(Long userId, Long workId);
    Page<WorkVO> listWorks(Long userId, WorkQueryDTO query);
    Work updateWork(Long userId, Long workId, WorkPublishDTO dto);
    void deleteWork(Long userId, Long workId);
    void incrementViewCount(Long workId);
}
