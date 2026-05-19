package com.example.mcpgateway.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class CodeSearchResultVO {
    private Long workId;
    private String projectKey;
    private String filePath;
    private String language;
    private String category;
    private Integer chunkIndex;
    private Integer startLine;
    private Integer endLine;
    private String symbols;
    private String content;
}
