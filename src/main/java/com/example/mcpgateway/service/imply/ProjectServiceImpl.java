package com.example.mcpgateway.service.imply;

import cn.hutool.core.util.IdUtil;
import com.example.mcpgateway.dto.ProjectUploadVO;
import com.example.mcpgateway.dto.WorkPublishDTO;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.service.CodeReviewAgentService;
import com.example.mcpgateway.service.CodeReviewIndexService;
import com.example.mcpgateway.service.ProjectService;
import com.example.mcpgateway.service.WorkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectServiceImpl implements ProjectService {

    private static final long MAX_PROJECT_BYTES = 200L * 1024 * 1024;
    private static final long MAX_UNZIPPED_BYTES = 500L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 6000;
    private static final List<String> ENTRY_CANDIDATES = List.of(
            "dist/index.html",
            "build/index.html",
            "index.html",
            "frontend/dist/index.html",
            "frontend/build/index.html",
            "frontend/index.html",
            "web/index.html",
            "public/index.html"
    );

    private final WorkService workService;
    private final WorkProjectMapper workProjectMapper;
    private final CodeReviewIndexService codeReviewIndexService;
    private final CodeReviewAgentService codeReviewAgentService;
    private final ProjectApiConfigService projectApiConfigService;

    @Value("${app.projects.storage-path:data/vibecoding-projects}")
    private String storagePath;

    @Override
    public ProjectUploadVO uploadProject(Long userId, String title, String summary, String tags, MultipartFile file) {
        if (userId == null) {
            throw new RuntimeException("未登录");
        }
        if (file == null || file.isEmpty()) {
            throw new RuntimeException("项目包不能为空");
        }
        if (file.getSize() > MAX_PROJECT_BYTES) {
            throw new RuntimeException("项目包不能超过 200MB");
        }
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!originalName.endsWith(".zip")) {
            throw new RuntimeException("当前仅支持上传 ZIP 项目包");
        }

        String projectKey = IdUtil.fastSimpleUUID();
        Path projectRoot = Paths.get(storagePath).toAbsolutePath().normalize().resolve(projectKey);
        try {
            Files.createDirectories(projectRoot);
            unzip(file, projectRoot);
            Path appRoot = resolveAppRoot(projectRoot);
            String entryPath = findEntryPath(appRoot);
            if (entryPath != null) {
                normalizeHtmlEntry(appRoot.resolve(entryPath));
            }
            String runtimeType = detectRuntimeType(appRoot);
            projectApiConfigService.writeProjectApiConfig(appRoot);

            WorkPublishDTO dto = new WorkPublishDTO();
            dto.setTitle(title);
            dto.setContent(summary);
            dto.setTags(tags == null || tags.isBlank() ? "可运行项目,Vibe Coding" : tags);
            dto.setCoverUrl(defaultCoverUrl(runtimeType));
            Work work = workService.publish(userId, dto);

            String projectRelativeEntry = entryPath == null
                    ? "SOURCE_ONLY"
                    : projectRoot.relativize(appRoot.resolve(entryPath)).toString().replace('\\', '/');
            String previewUrl = entryPath == null
                    ? "/api/previews/work-preview.html?id=" + work.getId()
                    : "/api/project-assets/" + projectKey + "/" + projectRelativeEntry;
            WorkProject project = new WorkProject();
            project.setWorkId(work.getId());
            project.setProjectKey(projectKey);
            project.setProjectName(title);
            project.setSourceType("UPLOAD");
            project.setRuntimeType(runtimeType);
            project.setStoragePath(appRoot.toString());
            project.setEntryPath(projectRelativeEntry);
            project.setPreviewUrl(previewUrl);
            project.setOpenUrl(previewUrl);
            project.setStatus(entryPath == null ? "NEEDS_BUILD" : "READY");
            fillRuntimeHints(appRoot, project);
            workProjectMapper.insert(project);
            // 上传完成后立即创建审查任务；ES 索引只是增强召回，不能阻断 Agent 审查。
            codeReviewAgentService.reviewProject(project);
            codeReviewIndexService.indexProject(project);

            return new ProjectUploadVO(work.getId(), projectKey, runtimeType, previewUrl, previewUrl, project.getStatus(), "RUNNING");
        } catch (Exception e) {
            log.error("上传项目包失败", e);
            throw new RuntimeException("上传项目包失败：" + e.getMessage(), e);
        }
    }

    private void unzip(MultipartFile file, Path projectRoot) throws IOException {
        long totalBytes = 0;
        int entries = 0;
        try (InputStream inputStream = file.getInputStream();
             ZipInputStream zipInputStream = new ZipInputStream(inputStream)) {
            ZipEntry entry;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP 文件数量过多");
                }
                Path target = projectRoot.resolve(entry.getName()).normalize();
                if (!target.startsWith(projectRoot)) {
                    throw new IOException("ZIP 包含非法路径");
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    long copied = Files.copy(zipInputStream, target);
                    totalBytes += copied;
                    if (totalBytes > MAX_UNZIPPED_BYTES) {
                        throw new IOException("ZIP 解压后不能超过 500MB");
                    }
                }
                zipInputStream.closeEntry();
            }
        }
    }

    private Path resolveAppRoot(Path projectRoot) {
        if (hasKnownEntry(projectRoot)) {
            return projectRoot;
        }
        try (var children = Files.list(projectRoot)) {
            List<Path> directories = children.filter(Files::isDirectory).toList();
            if (directories.size() == 1 && (hasKnownEntry(directories.get(0)) || !hasProjectMarkers(projectRoot))) {
                return directories.get(0);
            }
        } catch (IOException e) {
            throw new RuntimeException("读取项目目录失败", e);
        }
        return projectRoot;
    }

    private boolean hasKnownEntry(Path root) {
        return ENTRY_CANDIDATES.stream().anyMatch(candidate -> Files.exists(root.resolve(candidate)));
    }

    private String findEntryPath(Path projectRoot) {
        for (String candidate : ENTRY_CANDIDATES) {
            if (Files.exists(projectRoot.resolve(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    private boolean hasProjectMarkers(Path projectRoot) {
        return List.of("package.json", "pom.xml", "build.gradle", "settings.gradle", "CMakeLists.txt",
                        "requirements.txt", "pyproject.toml", "go.mod", "Cargo.toml", "README.md")
                .stream()
                .anyMatch(marker -> Files.exists(projectRoot.resolve(marker)));
    }

    private void normalizeHtmlEntry(Path entryPath) throws IOException {
        String html = Files.readString(entryPath);
        String normalized = html
                .replace("src=\"/assets/", "src=\"./assets/")
                .replace("href=\"/assets/", "href=\"./assets/")
                .replace("src='/assets/", "src='./assets/")
                .replace("href='/assets/", "href='./assets/");
        if (!html.equals(normalized)) {
            Files.writeString(entryPath, normalized);
        }
    }

    private String detectRuntimeType(Path projectRoot) {
        if (Files.exists(projectRoot.resolve("backend/requirements.txt"))) {
            return "FASTAPI_FULLSTACK";
        }
        if (Files.exists(projectRoot.resolve("CMakeLists.txt"))) {
            return "CPP_FULLSTACK";
        }
        if (Files.exists(projectRoot.resolve("package.json")) || Files.exists(projectRoot.resolve("frontend/package.json"))) {
            return "NODE_FRONTEND";
        }
        return "STATIC";
    }

    private void fillRuntimeHints(Path projectRoot, WorkProject project) {
        if (Files.exists(projectRoot.resolve("backend/requirements.txt"))) {
            project.setBackendCommand("cd backend && uvicorn app.main:app --host 0.0.0.0 --port ${PORT}");
            project.setBackendPort(8000);
        }
        if (Files.exists(projectRoot.resolve("frontend/package.json"))) {
            project.setFrontendCommand("cd frontend && npm install && npm run dev -- --host 0.0.0.0 --port ${PORT}");
            project.setFrontendPort(5173);
        } else if (Files.exists(projectRoot.resolve("package.json"))) {
            project.setFrontendCommand("npm install && npm run dev -- --host 0.0.0.0 --port ${PORT}");
            project.setFrontendPort(5173);
        }
        if (Files.exists(projectRoot.resolve("CMakeLists.txt"))) {
            project.setBackendCommand("cmake -S . -B build && cmake --build build -j2");
            project.setBackendPort(8765);
        }
    }

    private String defaultCoverUrl(String runtimeType) {
        return switch (runtimeType) {
            case "FASTAPI_FULLSTACK" -> "https://images.unsplash.com/photo-1515879218367-8466d910aaa4?auto=format&fit=crop&w=900&q=80";
            case "CPP_FULLSTACK" -> "https://images.unsplash.com/photo-1518005020951-eccb494ad742?auto=format&fit=crop&w=900&q=80";
            case "NODE_FRONTEND" -> "https://images.unsplash.com/photo-1498050108023-c5249f4df085?auto=format&fit=crop&w=900&q=80";
            default -> "https://images.unsplash.com/photo-1461749280684-dccba630e2f6?auto=format&fit=crop&w=900&q=80";
        };
    }
}
