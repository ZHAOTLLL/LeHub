package com.example.mcpgateway.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.example.mcpgateway.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("work_project")
public class WorkProject extends BaseEntity {
    private Long workId;
    private String projectKey;
    private String projectName;
    private String sourceType;
    private String runtimeType;
    private String storagePath;
    private String entryPath;
    private String previewUrl;
    private String openUrl;
    private String backendCommand;
    private String frontendCommand;
    private Integer backendPort;
    private Integer frontendPort;
    private String status;
}
