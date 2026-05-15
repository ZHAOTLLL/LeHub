package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("file_info")
public class FileInfo extends BaseEntity {
    private String fileName;
    private String originalName;
    private String bucketName;
    private String objectName;
    private Long fileSize;
    private String contentType;
    private String sha256;
    private String thumbnailUrl;
    private String uploadStatus;
    private String url;
}
