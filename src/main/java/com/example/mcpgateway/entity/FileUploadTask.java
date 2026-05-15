package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("file_upload_task")
public class FileUploadTask extends BaseEntity {
    private String uploadId;
    private String fileName;
    private Long fileSize;
    private Long chunkSize;
    private Integer totalChunks;
    private String sha256;
    private String contentType;
    private String bucketName;
    private String objectName;
    private String status;
    private Long fileId;
}
