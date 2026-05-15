# 04. 文件上传与对象存储

## 模块目标

负责封面、图片、项目包等文件上传和访问。当前支持单文件上传、SHA-256 秒传、分片上传、MinIO 存储、预签名 URL 和缩略图占位。

## 用户需求

- 普通图片可以直接上传。
- 大文件或项目 ZIP 可以分片上传。
- 已经上传过的相同文件可以秒传。
- 文件访问不应暴露真实对象存储细节。
- 图片上传后可以生成缩略图。
- 私有文件可以通过 MinIO 预签名 URL 临时访问。

## 当前接口

- `POST /api/files/upload`
- `POST /api/files/multipart/init`
- `POST /api/files/multipart/{uploadId}/chunks/{chunkIndex}`
- `POST /api/files/multipart/{uploadId}/complete`
- `GET /api/files/{id}`
- `GET /api/files/{id}/url`
- `GET /api/files/{id}/presigned-url`
- `POST /api/files/{id}/thumbnail`

## 主要代码

- `FileController`
- `FileServiceImpl`
- `FileMapper`
- `FileUploadTaskMapper`
- `MinIOConfig`

## 数据表

- `file_info`
- `file_upload_task`

## 单文件上传流程

```text
POST /api/files/upload
  -> 计算 sha256
  -> 查 file_info.uk_file_sha256
  -> 命中则秒传返回已有 FileInfo
  -> 未命中则上传 MinIO
  -> 写 file_info
  -> 异步 generateThumbnail
```

## 分片上传流程

```text
initUpload
  -> 创建 file_upload_task
  -> 返回 uploadId、totalChunks、chunkSize

uploadChunk
  -> 保存到 data/file-upload-chunks/{uploadId}/{chunkIndex}.part

completeUpload
  -> 检查分片完整
  -> 本地合并
  -> 校验 sha256
  -> 上传 MinIO
  -> 写 file_info
  -> 更新 file_upload_task
```

## MinIO 访问

配置位于 `application.yml`：

```yaml
app:
  minio:
    endpoint: ${APP_MINIO_ENDPOINT:http://localhost:9000}
    access-key: ${APP_MINIO_ACCESS_KEY:minioadmin}
    secret-key: ${APP_MINIO_SECRET_KEY:minioadmin123}
    bucket: ${APP_MINIO_BUCKET:vibe-coding}
```

预签名 URL 使用 `MinioClient#getPresignedObjectUrl`，有效期当前为 30 分钟。

## 当前边界

- 缩略图生成当前只把图片自身 URL 写入 `thumbnail_url`，还不是实际压缩图。
- 分片合并先落本地磁盘，不是 MinIO 原生 multipart。
- 上传分片没有细粒度鉴权和过期清理。
- 文件 URL `/api/files/{objectName}/object` 当前需要确认是否已有资源映射或下载接口承接。

## AI 续写注意事项

- 文件秒传必须以 sha256 为准，不要只用文件名判断。
- 分片完成时必须校验缺失分片和 sha256。
- 后续做项目 ZIP 上传时，必须防 Zip Slip：解压路径必须 normalize 并校验仍在目标目录下。
- 用户上传的可执行项目不能直接运行，必须进入沙箱设计。

## 后续任务

- 真正生成缩略图，例如 Thumbnailator 或 ImageIO。
- MinIO 原生 multipart upload。
- 分片上传断点续传查询接口。
- 上传任务过期清理。
- 文件下载代理接口。
- 文件权限：公开、私有、仅作者、管理员。

