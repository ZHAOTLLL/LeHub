package com.example.mcpgateway.service.imply;

import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.dto.CodeSearchResultVO;
import com.example.mcpgateway.entity.ProjectCodeChunk;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.repository.ProjectCodeChunkRepository;
import com.example.mcpgateway.service.CodeReviewIndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class CodeReviewIndexServiceImpl implements CodeReviewIndexService {

    private static final int MAX_INDEX_FILES = 1200;
    private static final int MAX_FILE_BYTES = 256 * 1024;
    private static final int CHUNK_LINES = 80;
    private static final int CHUNK_OVERLAP = 12;

    private static final Set<String> SKIP_DIRS = Set.of(
            ".git", ".idea", ".vscode", ".venv", "venv", "node_modules", "dist", "build",
            "target", ".gradle", ".mvn", "__pycache__", ".pytest_cache", "coverage", ".next"
    );

    private static final Set<String> SOURCE_EXTENSIONS = Set.of(
            "java", "kt", "js", "jsx", "ts", "tsx", "vue", "py", "go", "rs", "cpp", "cc",
            "cxx", "c", "h", "hpp", "cs", "php", "rb", "lua", "sql", "sh"
    );

    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            "md", "txt", "json", "yaml", "yml", "xml", "toml", "properties", "env",
            "dockerfile", "gradle", "cmake", "conf", "ini", "html", "css", "scss"
    );

    private final ProjectCodeChunkRepository projectCodeChunkRepository;
    private final WorkProjectMapper workProjectMapper;

    @Async("taskExecutor")
    @Override
    public void indexProject(WorkProject project) {
        if (project == null || project.getProjectKey() == null || project.getStoragePath() == null) {
            return;
        }
        Path root = Path.of(project.getStoragePath()).toAbsolutePath().normalize();
        if (!Files.exists(root)) {
            log.warn("代码索引跳过，项目目录不存在: {}", root);
            return;
        }
        try {
            projectCodeChunkRepository.deleteByProjectKey(project.getProjectKey());
            List<ProjectCodeChunk> chunks = new ArrayList<>();
            try (Stream<Path> stream = Files.walk(root)) {
                List<Path> files = stream
                        .filter(Files::isRegularFile)
                        .filter(path -> shouldIndex(root, path))
                        .sorted(Comparator.comparing(path -> root.relativize(path).toString()))
                        .limit(MAX_INDEX_FILES)
                        .toList();
                for (Path file : files) {
                    try {
                        chunks.addAll(chunksFor(project, root, file));
                    } catch (IOException e) {
                        log.debug("代码索引跳过不可读取文件: {}", file, e);
                    }
                }
            }
            if (!chunks.isEmpty()) {
                projectCodeChunkRepository.saveAll(chunks);
            }
            log.info("代码索引完成，projectKey={}, chunks={}", project.getProjectKey(), chunks.size());
        } catch (Exception e) {
            log.warn("代码索引失败，projectKey={}", project.getProjectKey(), e);
        }
    }

    @Override
    public List<CodeSearchResultVO> search(Long workId, String query, int size) {
        WorkProject project = requireProject(workId);
        int safeSize = Math.min(Math.max(size, 1), 20);
        PageRequest pageRequest = PageRequest.of(0, safeSize);
        String safeQuery = query == null ? "" : query.trim();
        if (safeQuery.isEmpty()) {
            return projectCodeChunkRepository.findByProjectKey(project.getProjectKey(), pageRequest)
                    .getContent()
                    .stream()
                    .map(this::toVo)
                    .toList();
        }
        return projectCodeChunkRepository.searchByProjectKey(project.getProjectKey(), safeQuery, pageRequest)
                .getContent()
                .stream()
                .map(this::toVo)
                .toList();
    }

    private WorkProject requireProject(Long workId) {
        WorkProject project = workProjectMapper.selectOne(new LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, workId)
                .eq(WorkProject::getDeleted, 0)
                .last("LIMIT 1"));
        if (project == null) {
            throw new RuntimeException("项目不存在");
        }
        return project;
    }

    private boolean shouldIndex(Path root, Path file) {
        Path relative = root.relativize(file);
        for (Path part : relative) {
            if (SKIP_DIRS.contains(part.toString().toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String extension = extension(fileName);
        if (isSecretEnvFile(fileName)) {
            return false;
        }
        if (!SOURCE_EXTENSIONS.contains(extension) && !TEXT_EXTENSIONS.contains(extension) && !isKnownTextFile(fileName)) {
            return false;
        }
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                return false;
            }
            byte[] head = Files.readAllBytes(file);
            return !looksBinary(head);
        } catch (IOException e) {
            return false;
        }
    }

    private List<ProjectCodeChunk> chunksFor(WorkProject project, Path root, Path file) throws IOException {
        String relativePath = root.relativize(file).toString().replace('\\', '/');
        String content = Files.readString(file, StandardCharsets.UTF_8);
        List<String> lines = content.lines().toList();
        if (lines.isEmpty()) {
            return List.of();
        }
        String fileName = file.getFileName().toString();
        String extension = extension(fileName.toLowerCase(Locale.ROOT));
        String language = language(extension, fileName);
        String category = category(relativePath, fileName);
        String sha256 = DigestUtil.sha256Hex(content);
        List<ProjectCodeChunk> chunks = new ArrayList<>();
        int start = 0;
        int chunkIndex = 0;
        while (start < lines.size()) {
            int end = Math.min(start + CHUNK_LINES, lines.size());
            String chunkContent = String.join("\n", lines.subList(start, end));
            ProjectCodeChunk chunk = new ProjectCodeChunk();
            chunk.setId(project.getProjectKey() + ":" + DigestUtil.sha256Hex(relativePath).substring(0, 12)
                    + ":" + sha256.substring(0, 12) + ":" + chunkIndex);
            chunk.setWorkId(project.getWorkId());
            chunk.setProjectKey(project.getProjectKey());
            chunk.setSourceType(project.getSourceType());
            chunk.setRuntimeType(project.getRuntimeType());
            chunk.setFilePath(relativePath);
            chunk.setFileName(fileName);
            chunk.setExtension(extension);
            chunk.setLanguage(language);
            chunk.setCategory(category);
            chunk.setChunkIndex(chunkIndex);
            chunk.setStartLine(start + 1);
            chunk.setEndLine(end);
            chunk.setSymbols(extractSymbols(language, lines.subList(start, end)));
            chunk.setContent(chunkContent);
            chunk.setSha256(sha256);
            chunk.setIndexedAt(LocalDateTime.now());
            chunks.add(chunk);
            if (end == lines.size()) {
                break;
            }
            start = Math.max(end - CHUNK_OVERLAP, start + 1);
            chunkIndex++;
        }
        return chunks;
    }

    private String extractSymbols(String language, List<String> lines) {
        List<String> symbols = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isBlank()) {
                continue;
            }
            if (("java".equals(language) || "typescript".equals(language) || "javascript".equals(language))
                    && (trimmed.contains(" class ") || trimmed.startsWith("class ")
                    || trimmed.contains(" interface ") || trimmed.startsWith("interface ")
                    || trimmed.matches(".*\\b(public|private|protected|function|const|let)\\b.*\\(.*"))) {
                symbols.add(trimmed);
            } else if ("python".equals(language) && (trimmed.startsWith("def ") || trimmed.startsWith("class "))) {
                symbols.add(trimmed);
            } else if (("cpp".equals(language) || "c".equals(language)) && trimmed.matches(".*[A-Za-z_][A-Za-z0-9_:<>~]*\\s*\\(.*\\).*")) {
                symbols.add(trimmed);
            }
            if (symbols.size() >= 12) {
                break;
            }
        }
        return String.join("\n", symbols);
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

    private boolean isKnownTextFile(String fileName) {
        return "dockerfile".equals(fileName)
                || "makefile".equals(fileName)
                || "pom.xml".equals(fileName)
                || "package.json".equals(fileName)
                || "requirements.txt".equals(fileName)
                || "readme.md".equals(fileName);
    }

    private boolean isSecretEnvFile(String fileName) {
        return fileName.equals(".env")
                || fileName.startsWith(".env.")
                || fileName.endsWith(".env")
                || fileName.equals(".env.local");
    }

    private String extension(String fileName) {
        if ("dockerfile".equals(fileName) || "makefile".equals(fileName)) {
            return fileName;
        }
        int index = fileName.lastIndexOf('.');
        return index < 0 ? "" : fileName.substring(index + 1);
    }

    private String language(String extension, String fileName) {
        return switch (extension) {
            case "java" -> "java";
            case "kt" -> "kotlin";
            case "js", "jsx" -> "javascript";
            case "ts", "tsx" -> "typescript";
            case "vue" -> "vue";
            case "py" -> "python";
            case "cpp", "cc", "cxx", "hpp" -> "cpp";
            case "c", "h" -> "c";
            case "go" -> "go";
            case "rs" -> "rust";
            case "lua" -> "lua";
            case "sh" -> "shell";
            case "sql" -> "sql";
            case "html" -> "html";
            case "css", "scss" -> "css";
            case "json", "yaml", "yml", "xml", "toml", "properties", "env", "conf", "ini" -> "config";
            case "md", "txt" -> "docs";
            default -> fileName.toLowerCase(Locale.ROOT);
        };
    }

    private String category(String relativePath, String fileName) {
        String lowerPath = relativePath.toLowerCase(Locale.ROOT);
        String lowerName = fileName.toLowerCase(Locale.ROOT);
        if (lowerName.equals("pom.xml") || lowerName.equals("package.json") || lowerName.equals("requirements.txt")
                || lowerName.equals("cmakelists.txt") || lowerName.equals("dockerfile") || lowerName.endsWith(".gradle")) {
            return "build";
        }
        if (lowerName.startsWith(".env") || lowerName.contains("application.") || lowerName.endsWith(".properties")
                || lowerName.endsWith(".yml") || lowerName.endsWith(".yaml") || lowerPath.contains("/config/")) {
            return "config";
        }
        if (lowerPath.contains("/test/") || lowerPath.contains("/tests/") || lowerName.contains(".test.") || lowerName.contains(".spec.")) {
            return "test";
        }
        if (lowerName.endsWith(".md") || lowerName.endsWith(".txt")) {
            return "docs";
        }
        return "source";
    }

    private CodeSearchResultVO toVo(ProjectCodeChunk chunk) {
        return new CodeSearchResultVO(
                chunk.getWorkId(),
                chunk.getProjectKey(),
                chunk.getFilePath(),
                chunk.getLanguage(),
                chunk.getCategory(),
                chunk.getChunkIndex(),
                chunk.getStartLine(),
                chunk.getEndLine(),
                chunk.getSymbols(),
                chunk.getContent()
        );
    }
}
