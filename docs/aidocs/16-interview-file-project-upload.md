# 16. 面试专题：文件与项目上传

## 简历对应描述

接入 MinIO 对象存储，支持普通上传、SHA-256 秒传、分片上传和预签名 URL；上传 ZIP 项目包后解析入口文件，生成可预览作品并保存项目元信息。

## 需求目标

平台不只是发布文字作品，还需要上传封面、图片、资源文件，以及完整项目 ZIP 包。这个模块拆成两部分：

- 文件上传：面向图片、封面、普通资源，存入 MinIO。
- 项目上传：面向 ZIP 项目包，解压、识别入口、创建作品和项目元信息。

## 核心代码路径

文件上传：

- `FileController`
- `FileServiceImpl`
- `FileInfo`
- `FileUploadTask`
- `MinIOConfig`

项目上传：

- `ProjectController`
- `ProjectServiceImpl`
- `WorkProject`
- `WorkProjectMapper`
- `WebConfig`

## MinIO 普通上传

`FileServiceImpl.upload` 流程：

```java
public FileInfo upload(MultipartFile file) {
    // 1. 确保 MinIO bucket 存在；不存在就创建。
    ensureBucket();
    // 2. 取原始文件名，例如 cover.png。
    String originalName = file.getOriginalFilename();
    // 3. 提取扩展名，例如 .png。
    String ext = extension(originalName);
    // 4. 用 UUID 生成对象名，避免用户上传同名文件互相覆盖。
    String objectName = IdUtil.fastSimpleUUID() + ext;

    String sha256;
    try (InputStream inputStream = file.getInputStream()) {
        // 5. 先计算文件内容 hash，用于秒传判断。
        sha256 = sha256(inputStream);
    }

    // 6. 查 MySQL 元信息表，如果相同 sha256 已存在，说明文件内容上传过。
    FileInfo existing = findBySha256(sha256);
    if (existing != null) {
        // 7. 秒传：不再上传 MinIO，直接返回已有文件记录。
        return existing;
    }

    try (InputStream inputStream = file.getInputStream()) {
        // 8. 真正把文件流写入 MinIO。
        minioClient.putObject(
            PutObjectArgs.builder()
                .bucket(bucketName)              // 存到哪个 bucket
                .object(objectName)              // 对象名，相当于 MinIO 里的文件路径
                .stream(inputStream, file.getSize(), -1) // 文件流和大小
                .contentType(file.getContentType())      // MIME 类型，例如 image/png
                .build()
        );
    }

    // 9. MinIO 只存对象本体；MySQL 保存可查询的文件元信息。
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
    fileMapper.insert(fileInfo);
    // 10. 异步缩略图任务放在独立 Bean 中，避免同类自调用导致 @Async 失效。
    fileThumbnailService.generateThumbnail(fileInfo.getId());
    return fileInfo;
}
```

代码备注：

- `MultipartFile` 是 Spring MVC 接收上传文件的对象。
- `minioClient.putObject` 是真正调用 MinIO 的地方。
- `fileMapper.insert(fileInfo)` 是写 MySQL 元信息，不是写文件本体。

关键点：

- `ensureBucket` 确保 bucket 存在。
- 先算 SHA-256，再判断是否已存在，实现秒传。
- 对象名使用 UUID，避免原文件名冲突。
- 文件元信息落 MySQL，真实对象落 MinIO。

## SHA-256 秒传

计算 SHA-256：

```java
private String sha256(InputStream inputStream) throws Exception {
    // 创建 SHA-256 摘要算法对象。
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    // DigestInputStream 会在读取文件流的同时更新 digest。
    try (DigestInputStream digestInputStream = new DigestInputStream(inputStream, digest)) {
        // 把流读完但不保存内容，只为了计算 hash。
        digestInputStream.transferTo(OutputStream.nullOutputStream());
    }
    // 把二进制 hash 转成十六进制字符串。
    return HexFormat.of().formatHex(digest.digest());
}
```

代码备注：

- 这里不会把整个文件一次性读进内存，而是流式读取。
- 同样内容的文件 SHA-256 一样，所以可以用它做秒传。

查重：

```java
private FileInfo findBySha256(String sha256) {
    return fileMapper.selectOne(new LambdaQueryWrapper<FileInfo>()
            // 查内容 hash 相同的文件。
            .eq(FileInfo::getSha256, sha256)
            // 排除逻辑删除的记录。
            .eq(FileInfo::getDeleted, 0)
            // 只取一条，避免重复数据导致报错。
            .last("LIMIT 1"));
}
```

秒传逻辑是：如果相同内容的文件已经上传过，就直接返回已有 `FileInfo`，不再重复上传 MinIO。

## 分片上传

分片上传分三步。

第一步，初始化上传任务：

```java
public FileUploadInitVO initUpload(FileUploadInitDTO dto) {
    // 1. 如果前端提前算了 sha256，先尝试秒传。
    FileInfo existing = dto.getSha256() == null ? null : findBySha256(dto.getSha256());
    if (existing != null) {
        // 秒传命中：uploadId 为空，前端不用再传分片。
        return new FileUploadInitVO(null, true, existing, 0, dto.getChunkSize());
    }

    // 2. 默认分片大小 5MB。
    long chunkSize = dto.getChunkSize() == null ? 5L * 1024 * 1024 : dto.getChunkSize();
    // 3. 根据文件总大小和分片大小计算分片数量。
    int totalChunks = (int) Math.ceil(dto.getFileSize() * 1.0 / chunkSize);
    // 4. uploadId 是本次分片上传任务 ID。
    String uploadId = IdUtil.fastSimpleUUID();

    // 5. 保存上传任务，后续上传分片和合并都靠 uploadId 找任务。
    FileUploadTask task = new FileUploadTask();
    task.setUploadId(uploadId);
    task.setFileName(dto.getFileName());
    task.setFileSize(dto.getFileSize());
    task.setChunkSize(chunkSize);
    task.setTotalChunks(totalChunks);
    task.setSha256(dto.getSha256());
    task.setObjectName(IdUtil.fastSimpleUUID() + extension(dto.getFileName()));
    task.setStatus("UPLOADING");
    fileUploadTaskMapper.insert(task);
    // 6. 返回 uploadId、分片数和分片大小给前端。
    return new FileUploadInitVO(uploadId, false, null, totalChunks, chunkSize);
}
```

代码备注：

- `FileUploadTask` 是分片上传的“任务单”。
- 前端拿到 `uploadId` 后，会按 `chunkIndex=0..totalChunks-1` 上传分片。

第二步，上传单个分片：

```java
public void uploadChunk(String uploadId, Integer chunkIndex, MultipartFile file) {
    // 1. 根据 uploadId 查上传任务。
    FileUploadTask task = requireUploadTask(uploadId);
    if (!"UPLOADING".equals(task.getStatus())) {
        throw new RuntimeException("上传任务状态不可写入");
    }
    // 2. 每个上传任务有自己的临时目录。
    Path dir = CHUNK_ROOT.resolve(uploadId);
    Files.createDirectories(dir);
    // 3. 分片文件名使用 0.part、1.part、2.part，方便合并时按顺序读。
    Path target = dir.resolve(chunkIndex + ".part");
    // 4. 把当前分片保存到本地磁盘。
    file.transferTo(target);
}
```

代码备注：

- 当前实现分片先落到应用服务器本地目录，不是直接进 MinIO。
- 合并时会检查每个分片是否存在，缺一个就失败。

第三步，合并分片：

```java
public FileUploadCompleteVO completeUpload(String uploadId) {
    // 1. 找到上传任务。
    FileUploadTask task = requireUploadTask(uploadId);
    Path dir = CHUNK_ROOT.resolve(uploadId);
    // 2. merged 是合并后的完整文件临时路径。
    Path merged = dir.resolve(task.getObjectName());

    try (FileOutputStream output = new FileOutputStream(merged.toFile())) {
        // 3. 按 chunkIndex 从 0 到 totalChunks-1 顺序合并。
        for (int i = 0; i < task.getTotalChunks(); i++) {
            Path part = dir.resolve(i + ".part");
            if (!Files.exists(part)) {
                // 任意分片缺失都不能合并。
                throw new RuntimeException("缺少分片: " + i);
            }
            Files.copy(part, output);
        }
    }

    // 4. 合并后重新计算完整文件 sha256，防止传输过程中损坏或被替换。
    String actualSha = sha256(Files.newInputStream(merged));
    if (task.getSha256() != null && !task.getSha256().equalsIgnoreCase(actualSha)) {
        throw new RuntimeException("文件校验失败");
    }

    // 5. 校验通过后上传 MinIO。
    minioClient.putObject(...);
    // 6. 保存 file_info，并把 upload_task 状态改成 COMPLETED。
    saveFileInfoAndCompleteTask();
}
```

代码备注：

- 这段是分片上传的“收口”：完整性检查、hash 校验、上传对象存储、更新数据库状态都在这里。
- 如果生产上文件很大，建议改成 MinIO 原生 multipart，减少本地磁盘压力。

当前实现是服务端本地合并后上传 MinIO。优点是简单可控，缺点是大文件会占用应用服务器磁盘和 IO。生产上可以升级为 MinIO 原生 multipart。

## 预签名 URL

```java
public String getPresignedUrl(Long id) {
    // 1. 先从 MySQL 查文件元信息，拿到 bucket 和 objectName。
    FileInfo file = fileMapper.selectById(id);
    return minioClient.getPresignedObjectUrl(
            GetPresignedObjectUrlArgs.builder()
                    // 2. 生成 GET 下载/访问链接。
                    .method(Method.GET)
                    .bucket(file.getBucketName())
                    .object(file.getObjectName())
                    // 3. 链接 30 分钟后过期。
                    .expiry(30, TimeUnit.MINUTES)
                    .build());
}
```

代码备注：

- 预签名 URL 是 MinIO 生成的临时访问链接。
- 前端不需要知道 MinIO 的账号密码。

意义：

- 前端拿到临时 URL 即可访问对象。
- 不暴露 MinIO access key 和 secret key。
- URL 过期后自动失效。

## ZIP 项目上传

`ProjectServiceImpl` 的安全限制：

```java
private static final long MAX_PROJECT_BYTES = 200L * 1024 * 1024;    // ZIP 原始包最大 200MB
private static final long MAX_UNZIPPED_BYTES = 500L * 1024 * 1024;  // 解压后最大 500MB
private static final int MAX_ZIP_ENTRIES = 6000;                    // ZIP 内文件数量最多 6000
```

代码备注：

- 这些限制是为了防止用户上传超大 ZIP 或 zip bomb。
- `MAX_UNZIPPED_BYTES` 比原始包大，因为压缩包解压后通常会变大。

入口文件候选：

```java
private static final List<String> ENTRY_CANDIDATES = List.of(
        "dist/index.html",          // Vite/React/Vue 常见构建产物
        "build/index.html",         // CRA 等项目常见构建产物
        "index.html",               // 纯静态项目根入口
        "frontend/dist/index.html", // 前端在 frontend 子目录且已构建
        "frontend/build/index.html",
        "frontend/index.html",      // 前端源码模式入口
        "web/index.html",           // C++/游戏项目常见 web 目录
        "public/index.html"
);
```

解压安全校验：

```java
Path target = projectRoot.resolve(entry.getName()).normalize();
if (!target.startsWith(projectRoot)) {
    throw new IOException("ZIP 包含非法路径");
}
```

代码备注：

- `resolve(entry.getName())`：把 ZIP 里的文件名拼到项目目录下。
- `normalize()`：消除 `..`、`.` 这类路径片段。
- `startsWith(projectRoot)`：确认最终路径还在项目目录里，防止写到系统其他地方。

这一步防止 zip slip，例如 ZIP 中包含 `../../etc/passwd` 这种恶意路径。

## 项目类型识别

```java
private String detectRuntimeType(Path projectRoot) {
    if (Files.exists(projectRoot.resolve("backend/requirements.txt"))) {
        // Python 后端项目，约定 backend/requirements.txt 存在。
        return "FASTAPI_FULLSTACK";
    }
    if (Files.exists(projectRoot.resolve("CMakeLists.txt"))) {
        // C++ 项目通常有 CMakeLists.txt。
        return "CPP_FULLSTACK";
    }
    if (Files.exists(projectRoot.resolve("package.json"))
            || Files.exists(projectRoot.resolve("frontend/package.json"))) {
        // Node/Vite/React/Vue 等前端项目。
        return "NODE_FRONTEND";
    }
    // 没识别出框架时，按纯静态项目处理。
    return "STATIC";
}
```

代码备注：

- 这里不是精确编译器，只是“项目类型探测”。
- 探测结果会保存到 `work_project.runtimeType`，供后续运行沙箱选择启动策略。

识别后会写入 `work_project.runtimeType`，方便后续 Runner 根据类型选择启动方式。

## 生成可预览作品

上传项目成功后：

```java
// 1. 上传项目后，先创建一条普通作品，让首页/搜索都能展示它。
WorkPublishDTO dto = new WorkPublishDTO();
dto.setTitle(title);
dto.setContent(summary);
dto.setTags(tags == null || tags.isBlank() ? "可运行项目,Vibe Coding" : tags);
dto.setCoverUrl(defaultCoverUrl(runtimeType));
Work work = workService.publish(userId, dto);

// 2. 生成浏览器可访问的预览地址。
String previewUrl = "/api/project-assets/" + projectKey + "/" + projectRelativeEntry;
// 3. 再写项目扩展表，记录入口文件、运行类型、预览地址。
WorkProject project = new WorkProject();
project.setWorkId(work.getId());
project.setProjectKey(projectKey);
project.setRuntimeType(runtimeType);
project.setStoragePath(appRoot.toString());
project.setEntryPath(projectRelativeEntry);
project.setPreviewUrl(previewUrl);
project.setOpenUrl(previewUrl);
project.setStatus("READY");
workProjectMapper.insert(project);
```

代码备注：

- `work` 表负责“内容平台展示”，`work_project` 表负责“项目怎么预览/怎么运行”。
- `previewUrl` 指向解压后的入口 HTML，前端 iframe 就加载这个 URL。

静态资源映射在 `WebConfig`：

```java
registry.addResourceHandler("/project-assets/**")
        .addResourceLocations("file:" + Paths.get(projectStoragePath).toAbsolutePath().normalize() + "/");
```

代码备注：

- 这是 Spring MVC 的静态资源映射。
- 浏览器访问 `/api/project-assets/...` 时，Spring 会到本地 `data/vibecoding-projects` 目录找文件。

所以前端可以用 iframe 或新窗口打开：

```text
/api/project-assets/{projectKey}/dist/index.html
```

## 面试介绍话术

可以这样说：

> 文件系统我接入了 MinIO，对象本体放 MinIO，元信息放 MySQL。普通上传时先计算 SHA-256，命中已有文件就直接秒传；大文件走分片上传，服务端保存分片，complete 时按顺序合并并校验 SHA-256，再上传 MinIO。访问文件时支持预签名 URL，避免暴露对象存储密钥。项目上传则支持 ZIP 包，解压前做大小、文件数量和路径穿越校验，然后探测 `dist/index.html`、`frontend/index.html` 等入口，创建作品并写 `work_project` 元信息，最终生成可预览 URL。

## 可能被拷打的问题

### 为什么文件本体不直接存 MySQL？

MySQL 不适合存大量二进制文件，会让表膨胀、备份变慢、查询性能下降。对象存储更适合保存文件本体，MySQL 保存元信息即可。

### SHA-256 秒传有什么风险？

理论上哈希碰撞概率极低。实际业务里还可以结合文件大小、contentType 一起校验。当前用 SHA-256 已经足够演示秒传。

### 分片上传为什么不直接用 MinIO multipart？

当前实现是服务端本地合并，逻辑直观，适合项目演示。生产上为了减少应用服务器磁盘和带宽压力，应该改为 MinIO multipart 或浏览器直传对象存储。

### ZIP 上传如何防止路径穿越？

解压每个 entry 时先 `resolve` 再 `normalize`，然后检查目标路径是否仍然以项目根目录开头。如果不是，就说明 ZIP 想写到项目目录外，直接拒绝。

### 用户上传后端项目为什么不直接运行？

不可信代码直接在 Spring 进程或宿主机运行风险很高，可能读文件、占 CPU、扫内网。当前只保存运行元信息和静态预览。生产上应该接 Docker Runner 或 Firecracker 沙箱，限制 CPU、内存、网络和文件系统。

### 预签名 URL 的好处是什么？

服务端生成短期访问 URL，前端无需知道 MinIO 密钥。URL 过期后失效，安全性比公开 bucket 更好。
