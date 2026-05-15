package com.example.mcpgateway.dto;

import com.example.mcpgateway.entity.FileInfo;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileUploadInitVO {
    private String uploadId;
    private Boolean instant;
    private FileInfo file;
    private Integer totalChunks;
    private Long chunkSize;
}
