package com.example.mcpgateway.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class ProjectUploadVO {
    private Long workId;
    private String projectKey;
    private String runtimeType;
    private String previewUrl;
    private String openUrl;
    private String status;
    private String reviewStatus;
}
