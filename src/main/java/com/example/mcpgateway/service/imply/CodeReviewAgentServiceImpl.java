package com.example.mcpgateway.service.imply;

import com.example.mcpgateway.dto.CodeSearchResultVO;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.service.CodeReviewAgentService;
import com.example.mcpgateway.service.CodeReviewIndexService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class CodeReviewAgentServiceImpl implements CodeReviewAgentService {

    private static final String REVIEW_PREFIX = "code-review:work:";
    private static final int LOCAL_SCAN_FILE_LIMIT = 24;
    private static final int LOCAL_SCAN_MAX_BYTES = 64 * 1024;
    private static final Set<String> LOCAL_SKIP_DIRS = Set.of(
            ".git", ".idea", ".vscode", "node_modules", "dist", "build", "target",
            ".venv", "venv", "__pycache__", ".pytest_cache", ".next", "coverage"
    );
    private static final Set<String> LOCAL_IMPORTANT_NAMES = Set.of(
            "package.json", "pom.xml", "requirements.txt", "pyproject.toml", "cmakelists.txt",
            "dockerfile", "readme.md", "vite.config.js", "vite.config.ts", "application.yml",
            "application.yaml", "application.properties"
    );
    private static final Set<String> LOCAL_EXTENSIONS = Set.of(
            "java", "js", "jsx", "ts", "tsx", "vue", "py", "go", "rs", "cpp", "c", "h",
            "hpp", "lua", "sh", "md", "json", "yml", "yaml", "toml", "properties", "html", "css"
    );

    private final CodeReviewIndexService codeReviewIndexService;
    private final ArkLlmClient arkLlmClient;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final WorkProjectMapper workProjectMapper;

    @Async("taskExecutor")
    @Override
    public void reviewProject(WorkProject project) {
        if (project == null || project.getWorkId() == null) {
            return;
        }
        String key = REVIEW_PREFIX + project.getWorkId();
        putReview(key, Map.of(
                "workId", project.getWorkId(),
                "projectKey", project.getProjectKey(),
                "status", "RUNNING",
                "model", arkLlmClient.model(),
                "startedAt", LocalDateTime.now().toString()
        ));

        try {
            String context = buildContext(project);
            String result;
            String status = "COMPLETED";
            if (arkLlmClient.isConfigured()) {
                result = arkLlmClient.generate(systemPrompt(), userPrompt(project, context), 1600);
            } else {
                status = "FALLBACK";
                result = fallbackReport(project, context, "missing_api_key_or_model");
            }
            putReview(key, Map.of(
                    "workId", project.getWorkId(),
                    "projectKey", project.getProjectKey(),
                    "status", status,
                    "model", arkLlmClient.model(),
                    "result", result,
                    "updatedAt", LocalDateTime.now().toString()
            ));
        } catch (Exception e) {
            log.warn("代码审查 Agent 失败，workId={}", project.getWorkId(), e);
            putReview(key, Map.of(
                "workId", project.getWorkId(),
                "projectKey", project.getProjectKey(),
                "status", "FAILED",
                "model", arkLlmClient.model(),
                "result", fallbackReport(project, buildLocalContext(project), e.getMessage()),
                "updatedAt", LocalDateTime.now().toString()
            ));
        }
    }

    @Override
    public Map<String, Object> getReview(Long workId) {
        String key = REVIEW_PREFIX + workId;
        String value = stringRedisTemplate.opsForValue().get(key);
        if (value != null && !value.isBlank()) {
            try {
                return objectMapper.readValue(value, new TypeReference<LinkedHashMap<String, Object>>() {
                });
            } catch (Exception e) {
                log.warn("代码审查报告缓存格式异常，删除后重新触发，workId={}", workId, e);
                stringRedisTemplate.delete(key);
            }
        }
        WorkProject project = workProjectMapper.selectOne(new LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, workId)
                .eq(WorkProject::getDeleted, 0)
                .last("LIMIT 1"));
        if (project != null) {
            reviewProject(project);
            return Map.of(
                    "workId", workId,
                    "projectKey", project.getProjectKey(),
                    "status", "RUNNING",
                    "model", arkLlmClient.model()
            );
        }
        return Map.of("workId", workId, "status", "NOT_FOUND");
    }

    @Override
    public Map<String, Object> rerunReview(Long workId) {
        String key = REVIEW_PREFIX + workId;
        stringRedisTemplate.delete(key);
        WorkProject project = workProjectMapper.selectOne(new LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, workId)
                .eq(WorkProject::getDeleted, 0)
                .last("LIMIT 1"));
        if (project == null) {
            return Map.of("workId", workId, "status", "NOT_FOUND");
        }
        reviewProject(project);
        return Map.of(
                "workId", workId,
                "projectKey", project.getProjectKey(),
                "status", "RUNNING",
                "model", arkLlmClient.model()
        );
    }

    private void putReview(String key, Map<String, Object> value) {
        try {
            stringRedisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(value), 1, TimeUnit.DAYS);
        } catch (Exception e) {
            log.warn("代码审查报告写入 Redis 失败，key={}", key, e);
        }
    }

    private String buildContext(WorkProject project) {
        StringBuilder builder = new StringBuilder();
        boolean hasSearchContext = false;
        try {
            hasSearchContext |= appendSearch(builder, "构建与依赖", codeReviewIndexService.search(project.getWorkId(),
                    "package.json pom.xml requirements.txt pyproject.toml CMakeLists.txt Dockerfile vite spring boot uvicorn", 8));
            hasSearchContext |= appendSearch(builder, "入口与运行", codeReviewIndexService.search(project.getWorkId(),
                    "main Application app uvicorn server listen port route controller websocket", 8));
            hasSearchContext |= appendSearch(builder, "安全风险", codeReviewIndexService.search(project.getWorkId(),
                    "password secret api_key token exec child_process Runtime ProcessBuilder eval shell .env", 8));
            hasSearchContext |= appendSearch(builder, "测试与文档", codeReviewIndexService.search(project.getWorkId(),
                    "test README docs script build run start", 6));
        } catch (Exception e) {
            builder.append("\n## ES+BM25 检索不可用\n").append(limit(e.getMessage(), 600)).append('\n');
        }
        if (!hasSearchContext) {
            builder.append(buildLocalContext(project));
        }
        return builder.toString();
    }

    private boolean appendSearch(StringBuilder builder, String title, List<CodeSearchResultVO> chunks) {
        builder.append("\n## ").append(title).append('\n');
        if (chunks == null || chunks.isEmpty()) {
            builder.append("未召回相关片段。\n");
            return false;
        }
        for (CodeSearchResultVO chunk : chunks) {
            builder.append("\n### ")
                    .append(chunk.getFilePath())
                    .append(":")
                    .append(chunk.getStartLine())
                    .append("-")
                    .append(chunk.getEndLine())
                    .append('\n');
            if (chunk.getSymbols() != null && !chunk.getSymbols().isBlank()) {
                builder.append("symbols:\n").append(limit(chunk.getSymbols(), 800)).append('\n');
            }
            builder.append("content:\n").append(limit(chunk.getContent(), 1800)).append('\n');
        }
        return true;
    }

    private String buildLocalContext(WorkProject project) {
        if (project == null || project.getStoragePath() == null) {
            return "\n## 本地代码扫描\n项目目录为空，无法扫描。\n";
        }
        Path root = Path.of(project.getStoragePath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            return "\n## 本地代码扫描\n项目目录不存在：" + root + "\n";
        }
        StringBuilder builder = new StringBuilder("\n## 本地代码扫描兜底\n");
        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> files = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> shouldUseLocalFile(root, path))
                    .sorted(Comparator.comparing(path -> localPriority(root, path)))
                    .limit(LOCAL_SCAN_FILE_LIMIT)
                    .toList();
            if (files.isEmpty()) {
                builder.append("未发现可审查的文本代码文件。\n");
                return builder.toString();
            }
            for (Path file : files) {
                appendLocalFile(builder, root, file);
            }
        } catch (Exception e) {
            builder.append("本地扫描失败：").append(limit(e.getMessage(), 600)).append('\n');
        }
        return builder.toString();
    }

    private boolean shouldUseLocalFile(Path root, Path file) {
        Path relative = root.relativize(file);
        for (Path part : relative) {
            if (LOCAL_SKIP_DIRS.contains(part.toString().toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (isSecretEnvFile(fileName)) {
            return false;
        }
        String extension = extension(fileName);
        if (!LOCAL_IMPORTANT_NAMES.contains(fileName) && !LOCAL_EXTENSIONS.contains(extension)) {
            return false;
        }
        try {
            return Files.size(file) <= LOCAL_SCAN_MAX_BYTES && !looksBinary(Files.readAllBytes(file));
        } catch (IOException e) {
            return false;
        }
    }

    private String localPriority(Path root, Path file) {
        String relative = root.relativize(file).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        int score = LOCAL_IMPORTANT_NAMES.contains(name) ? 0 : 50;
        if (relative.contains("/src/") || relative.startsWith("src/")) {
            score += 10;
        }
        if (relative.contains("test")) {
            score += 20;
        }
        return String.format("%03d:%s", score, relative);
    }

    private void appendLocalFile(StringBuilder builder, Path root, Path file) {
        try {
            String relative = root.relativize(file).toString().replace('\\', '/');
            String content = Files.readString(file, StandardCharsets.UTF_8);
            builder.append("\n### ").append(relative).append('\n')
                    .append(limit(content, 2200)).append('\n');
        } catch (IOException e) {
            builder.append("\n### ").append(root.relativize(file)).append("\n读取失败：")
                    .append(limit(e.getMessage(), 300)).append('\n');
        }
    }

    private boolean isSecretEnvFile(String fileName) {
        return fileName.equals(".env")
                || fileName.startsWith(".env.")
                || fileName.endsWith(".env")
                || fileName.equals(".env.local");
    }

    private String extension(String fileName) {
        int index = fileName.lastIndexOf('.');
        return index < 0 ? "" : fileName.substring(index + 1);
    }

    private boolean looksBinary(byte[] bytes) {
        int check = Math.min(bytes.length, 4096);
        for (int i = 0; i < check; i++) {
            if (bytes[i] == 0) {
                return true;
            }
        }
        return false;
    }

    private String systemPrompt() {
        return """
                你是一个谨慎的代码审查 Agent。请基于检索到的代码片段审查用户上传的 Vibe Coding 项目。
                要求：
                1. 不要编造未提供的文件内容。
                2. 输出中文 Markdown。
                3. 重点覆盖构建可行性、启动入口、安全风险、缺失配置、推荐构建命令。
                4. 给出结论等级：PASS / NEEDS_FIX / RISKY。
                5. 如果上下文不足，要明确写“需要进一步读取文件”。
                """;
    }

    private String userPrompt(WorkProject project, String context) {
        return """
                项目信息：
                - workId: %s
                - projectKey: %s
                - runtimeType: %s
                - status: %s
                - backendCommand: %s
                - frontendCommand: %s

                检索上下文：
                %s
                """.formatted(
                project.getWorkId(),
                project.getProjectKey(),
                project.getRuntimeType(),
                project.getStatus(),
                project.getBackendCommand(),
                project.getFrontendCommand(),
                context
        );
    }

    private String fallbackReport(WorkProject project, String context, String reason) {
        return """
                ## 代码审查报告

                结论等级：NEEDS_FIX

                大模型审查未完成，原因：%s

                已完成的本地步骤：
                - 项目已上传并写入 work_project。
                - ES+BM25 代码索引已触发。
                - 已尝试召回构建文件、入口文件、安全相关片段。

                建议优先检查：
                - 是否存在 package.json / pom.xml / requirements.txt / CMakeLists.txt。
                - 是否有明确启动入口和端口。
                - 是否包含 .env、明文密钥、危险命令执行。

                召回摘要：
                %s
                """.formatted(reason == null ? "unknown" : reason, limit(context, 3000));
    }

    private String limit(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max) + "\n...<truncated>";
    }
}
