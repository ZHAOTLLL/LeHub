package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.FileUploadCompleteVO;
import com.example.mcpgateway.dto.FileUploadInitDTO;
import com.example.mcpgateway.dto.FileUploadInitVO;
import com.example.mcpgateway.entity.FileInfo;
import org.springframework.web.multipart.MultipartFile;

public interface FileService {
    FileInfo upload(MultipartFile file);
    FileUploadInitVO initUpload(FileUploadInitDTO dto);
    void uploadChunk(String uploadId, Integer chunkIndex, MultipartFile file);
    FileUploadCompleteVO completeUpload(String uploadId);
    FileInfo getFileById(Long id);
    String getFileUrl(Long id);
    String getPresignedUrl(Long id);
    void generateThumbnail(Long id);
}
