package com.example.mcpgateway.service.imply;

import cn.hutool.core.util.IdUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.dto.FileUploadCompleteVO;
import com.example.mcpgateway.dto.FileUploadInitDTO;
import com.example.mcpgateway.dto.FileUploadInitVO;
import com.example.mcpgateway.entity.FileInfo;
import com.example.mcpgateway.entity.FileUploadTask;
import com.example.mcpgateway.mapper.FileMapper;
import com.example.mcpgateway.mapper.FileUploadTaskMapper;
import com.example.mcpgateway.service.FileService;
import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.http.Method;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileServiceImpl implements FileService {
    private final MinioClient minioClient;
    private final FileMapper fileMapper;
    private final FileUploadTaskMapper fileUploadTaskMapper;
    private final FileThumbnailService fileThumbnailService;

    @Value("${app.minio.bucket:vibe-coding}")
    private String bucketName;

    private static final Path CHUNK_ROOT = Path.of("data", "file-upload-chunks");

    @Override
    public FileInfo upload(MultipartFile file){
        try{
            ensureBucket();
            String originalName = file.getOriginalFilename();
            String ext = extension(originalName);
            String objectName = IdUtil.fastSimpleUUID() + ext;
            String sha256;
            try (InputStream inputStream = file.getInputStream()) {
                sha256 = sha256(inputStream);
            }
            FileInfo existing = findBySha256(sha256);
            if (existing != null) {
                return existing;
            }

            // 上传到MinIO
            try (InputStream inputStream = file.getInputStream()) {
                minioClient.putObject(
                        PutObjectArgs.builder()
                                .bucket(bucketName)
                                .object(objectName)
                                .stream(inputStream, file.getSize(), -1)
                                .contentType(file.getContentType())
                                .build()
                );
            }

            // 保存到数据库
            FileInfo fileInfo = new FileInfo();
            fileInfo.setFileName(objectName);
            fileInfo.setOriginalName(originalName);
            fileInfo.setBucketName(bucketName);
            fileInfo.setObjectName(objectName);
            fileInfo.setFileSize(file.getSize());
            fileInfo.setContentType(file.getContentType());
            fileInfo.setSha256(sha256);
            fileInfo.setUploadStatus("COMPLETED");
            fileInfo.setUrl("/api/files/" + objectName + "/object");
            if (isImage(fileInfo.getContentType())) {
                fileInfo.setThumbnailUrl(fileInfo.getUrl());
            }

            fileMapper.insert(fileInfo);

            // 异步方法放在独立 Bean 中调用，避免同类自调用导致 @Async 失效。
            fileThumbnailService.generateThumbnail(fileInfo.getId());

            return fileInfo;

        } catch (Exception e) {
            log.error("上传文件失败", e);
            throw new RuntimeException("上传文件失败", e);
        }
    }

    @Override
    public FileUploadInitVO initUpload(FileUploadInitDTO dto) {
        FileInfo existing = dto.getSha256() == null ? null : findBySha256(dto.getSha256());
        if (existing != null) {
            return new FileUploadInitVO(null, true, existing, 0, dto.getChunkSize());
        }
        long chunkSize = dto.getChunkSize() == null || dto.getChunkSize() <= 0 ? 5L * 1024 * 1024 : dto.getChunkSize();
        int totalChunks = dto.getTotalChunks() == null || dto.getTotalChunks() <= 0
                ? (int) Math.ceil(dto.getFileSize() * 1.0 / chunkSize)
                : dto.getTotalChunks();
        String uploadId = IdUtil.fastSimpleUUID();
        FileUploadTask task = new FileUploadTask();
        task.setUploadId(uploadId);
        task.setFileName(dto.getFileName());
        task.setFileSize(dto.getFileSize());
        task.setChunkSize(chunkSize);
        task.setTotalChunks(totalChunks);
        task.setSha256(dto.getSha256());
        task.setContentType(dto.getContentType());
        task.setBucketName(bucketName);
        task.setObjectName(IdUtil.fastSimpleUUID() + extension(dto.getFileName()));
        task.setStatus("UPLOADING");
        fileUploadTaskMapper.insert(task);
        return new FileUploadInitVO(uploadId, false, null, totalChunks, chunkSize);
    }

    @Override
    public void uploadChunk(String uploadId, Integer chunkIndex, MultipartFile file) {
        FileUploadTask task = requireUploadTask(uploadId);
        if (!"UPLOADING".equals(task.getStatus())) {
            throw new RuntimeException("上传任务状态不可写入");
        }
        if (chunkIndex == null || chunkIndex < 0 || chunkIndex >= task.getTotalChunks()) {
            throw new RuntimeException("分片序号非法");
        }
        try {
            Path dir = CHUNK_ROOT.resolve(uploadId);
            Files.createDirectories(dir);
            Path target = dir.resolve(chunkIndex + ".part");
            file.transferTo(target);
        } catch (Exception e) {
            throw new RuntimeException("上传分片失败", e);
        }
    }

    @Override
    public FileUploadCompleteVO completeUpload(String uploadId) {
        FileUploadTask task = requireUploadTask(uploadId);
        if ("COMPLETED".equals(task.getStatus()) && task.getFileId() != null) {
            return new FileUploadCompleteVO(uploadId, task.getStatus(), fileMapper.selectById(task.getFileId()));
        }
        try {
            ensureBucket();
            Path dir = CHUNK_ROOT.resolve(uploadId);
            Path merged = dir.resolve(task.getObjectName());
            try (FileOutputStream output = new FileOutputStream(merged.toFile())) {
                for (int i = 0; i < task.getTotalChunks(); i++) {
                    Path part = dir.resolve(i + ".part");
                    if (!Files.exists(part)) {
                        throw new RuntimeException("缺少分片: " + i);
                    }
                    Files.copy(part, output);
                }
            }
            String actualSha = sha256(Files.newInputStream(merged));
            if (task.getSha256() != null && !task.getSha256().isBlank() && !task.getSha256().equalsIgnoreCase(actualSha)) {
                throw new RuntimeException("文件校验失败");
            }
            FileInfo existing = findBySha256(actualSha);
            if (existing != null) {
                task.setStatus("COMPLETED");
                task.setFileId(existing.getId());
                fileUploadTaskMapper.updateById(task);
                return new FileUploadCompleteVO(uploadId, task.getStatus(), existing);
            }
            try (InputStream inputStream = Files.newInputStream(merged)) {
                minioClient.putObject(PutObjectArgs.builder()
                        .bucket(bucketName)
                        .object(task.getObjectName())
                        .stream(inputStream, Files.size(merged), -1)
                        .contentType(task.getContentType())
                        .build());
            }
            FileInfo fileInfo = new FileInfo();
            fileInfo.setFileName(task.getObjectName());
            fileInfo.setOriginalName(task.getFileName());
            fileInfo.setBucketName(bucketName);
            fileInfo.setObjectName(task.getObjectName());
            fileInfo.setFileSize(Files.size(merged));
            fileInfo.setContentType(task.getContentType());
            fileInfo.setSha256(actualSha);
            fileInfo.setUploadStatus("COMPLETED");
            fileInfo.setUrl("/api/files/" + task.getObjectName() + "/object");
            if (isImage(fileInfo.getContentType())) {
                fileInfo.setThumbnailUrl(fileInfo.getUrl());
            }
            fileMapper.insert(fileInfo);
            task.setStatus("COMPLETED");
            task.setFileId(fileInfo.getId());
            fileUploadTaskMapper.updateById(task);
            fileThumbnailService.generateThumbnail(fileInfo.getId());
            return new FileUploadCompleteVO(uploadId, task.getStatus(), fileInfo);
        } catch (RuntimeException e) {
            task.setStatus("FAILED");
            fileUploadTaskMapper.updateById(task);
            throw e;
        } catch (Exception e) {
            task.setStatus("FAILED");
            fileUploadTaskMapper.updateById(task);
            throw new RuntimeException("合并分片失败", e);
        }
    }

    @Override
    public FileInfo getFileById(Long id){
        return fileMapper.selectById(id);
    }

    @Override
    public String getFileUrl(Long id){
        FileInfo file=fileMapper.selectById(id);
        if(file==null){
            throw new RuntimeException("文件不存在");
        }
        return file.getUrl();
    }

    @Override
    public String getPresignedUrl(Long id) {
        FileInfo file = fileMapper.selectById(id);
        if (file == null) {
            throw new RuntimeException("文件不存在");
        }
        try {
            return minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(file.getBucketName())
                    .object(file.getObjectName())
                    .expiry(30, TimeUnit.MINUTES)
                    .build());
        } catch (Exception e) {
            throw new RuntimeException("生成预签名URL失败", e);
        }
    }

    @Override
    public void generateThumbnail(Long fileId) {
        // Controller 调用到这里后，再转给独立 Bean，保证 @Async 通过 Spring 代理生效。
        fileThumbnailService.generateThumbnail(fileId);
    }

    private void ensureBucket() throws Exception {
        boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!exists) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
        }
    }

    private FileInfo findBySha256(String sha256) {
        if (sha256 == null || sha256.isBlank()) {
            return null;
        }
        return fileMapper.selectOne(new LambdaQueryWrapper<FileInfo>()
                .eq(FileInfo::getSha256, sha256)
                .eq(FileInfo::getDeleted, 0)
                .last("LIMIT 1"));
    }

    private FileUploadTask requireUploadTask(String uploadId) {
        FileUploadTask task = fileUploadTaskMapper.selectOne(new LambdaQueryWrapper<FileUploadTask>()
                .eq(FileUploadTask::getUploadId, uploadId)
                .eq(FileUploadTask::getDeleted, 0)
                .last("LIMIT 1"));
        if (task == null) {
            throw new RuntimeException("上传任务不存在");
        }
        return task;
    }

    private String extension(String originalName) {
        if (originalName == null || !originalName.contains(".")) {
            return "";
        }
        return originalName.substring(originalName.lastIndexOf("."));
    }

    private boolean isImage(String contentType) {
        return contentType != null && contentType.startsWith("image/");
    }

    private String sha256(InputStream inputStream) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (DigestInputStream digestInputStream = new DigestInputStream(inputStream, digest)) {
            digestInputStream.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
