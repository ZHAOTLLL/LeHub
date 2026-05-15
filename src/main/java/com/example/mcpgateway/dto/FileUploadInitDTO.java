package com.example.mcpgateway.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class FileUploadInitDTO {
    @NotBlank(message = "文件名不能为空")
    private String fileName;
    @Min(value = 1, message = "文件大小必须大于0")
    private Long fileSize;
    private Long chunkSize = 5L * 1024 * 1024;
    private Integer totalChunks;
    private String sha256;
    private String contentType;
}
