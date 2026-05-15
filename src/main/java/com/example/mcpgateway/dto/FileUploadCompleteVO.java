package com.example.mcpgateway.dto;

import com.example.mcpgateway.entity.FileInfo;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileUploadCompleteVO {
    private String uploadId;
    private String status;
    private FileInfo file;
}
