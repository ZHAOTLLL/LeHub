package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.FileUploadCompleteVO;
import com.example.mcpgateway.dto.FileUploadInitDTO;
import com.example.mcpgateway.dto.FileUploadInitVO;
import com.example.mcpgateway.entity.FileInfo;
import com.example.mcpgateway.service.FileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;

    @PostMapping("/upload")
    public R<FileInfo> upload(@RequestParam("file") MultipartFile file) {
        FileInfo fileInfo = fileService.upload(file);
        return R.success(fileInfo);
    }

    @PostMapping("/multipart/init")
    public R<FileUploadInitVO> initUpload(@Valid @RequestBody FileUploadInitDTO dto) {
        return R.success(fileService.initUpload(dto));
    }

    @PostMapping("/multipart/{uploadId}/chunks/{chunkIndex}")
    public R<Void> uploadChunk(@PathVariable String uploadId,
                               @PathVariable Integer chunkIndex,
                               @RequestParam("file") MultipartFile file) {
        fileService.uploadChunk(uploadId, chunkIndex, file);
        return R.success(null);
    }

    @PostMapping("/multipart/{uploadId}/complete")
    public R<FileUploadCompleteVO> completeUpload(@PathVariable String uploadId) {
        return R.success(fileService.completeUpload(uploadId));
    }

    @GetMapping("/{id}")
    public R<FileInfo> getFile(@PathVariable Long id) {
        FileInfo file = fileService.getFileById(id);
        return R.success(file);
    }

    @GetMapping("/{id}/url")
    public R<String> getFileUrl(@PathVariable Long id) {
        String url = fileService.getFileUrl(id);
        return R.success(url);
    }

    @GetMapping("/{id}/presigned-url")
    public R<String> getPresignedUrl(@PathVariable Long id) {
        return R.success(fileService.getPresignedUrl(id));
    }

    @PostMapping("/{id}/thumbnail")
    public R<Void> generateThumbnail(@PathVariable Long id) {
        fileService.generateThumbnail(id);
        return R.success(null);
    }
}
