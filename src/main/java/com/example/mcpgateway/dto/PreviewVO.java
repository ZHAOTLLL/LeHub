package com.example.mcpgateway.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class PreviewVO {
    private Long workId;
    private String title;
    private String type;
    private String previewUrl;
    private String openUrl;
}
