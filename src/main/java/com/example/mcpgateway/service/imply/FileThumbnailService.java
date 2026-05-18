package com.example.mcpgateway.service.imply;

import com.example.mcpgateway.entity.FileInfo;
import com.example.mcpgateway.mapper.FileMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileThumbnailService {

    private final FileMapper fileMapper;

    @Async("taskExecutor")
    public void generateThumbnail(Long fileId) {
        try {
            FileInfo fileInfo = fileMapper.selectById(fileId);
            if (fileInfo == null) {
                return;
            }
            if (fileInfo.getContentType() != null && fileInfo.getContentType().startsWith("image/")) {
                // 示例项目先复用原图地址作为缩略图，真实项目可在这里接入图片压缩任务。
                fileInfo.setThumbnailUrl(fileInfo.getUrl());
                fileMapper.updateById(fileInfo);
            }
            log.info("生成缩略图完成，文件ID:{}", fileId);
        } catch (Exception e) {
            log.error("生成缩略图失败，文件ID:{}", fileId, e);
        }
    }
}
