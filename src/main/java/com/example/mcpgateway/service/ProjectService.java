package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.ProjectUploadVO;
import org.springframework.web.multipart.MultipartFile;

public interface ProjectService {
    ProjectUploadVO uploadProject(Long userId, String title, String summary, String tags, MultipartFile file);
}
