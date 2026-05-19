package com.example.mcpgateway.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.example.mcpgateway.service.imply.ProjectApiConfigService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

@Slf4j
@Order(5)
@Component
@RequiredArgsConstructor
public class SeedProjectBuildRunner implements ApplicationRunner {

    @Value("${app.seed-projects.source-path:src/main/resources/vibecoding-seed-works}")
    private String seedProjectsPath;

    @Value("${app.seed-projects.build.enabled:true}")
    private boolean buildEnabled;

    @Value("${app.seed-projects.build.force:false}")
    private boolean forceBuild;

    @Value("${app.seed-projects.build.log-path:data/seed-build-logs}")
    private String buildLogPath;

    @Value("${app.seed-projects.build.timeout-seconds:600}")
    private long timeoutSeconds;

    private final ProjectApiConfigService projectApiConfigService;

    @Override
    public void run(ApplicationArguments args) {
        if (!buildEnabled) {
            log.info("种子项目自动构建已关闭");
            return;
        }

        Path root = Path.of(seedProjectsPath).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("种子项目目录不存在: " + root);
        }

        try {
            projectApiConfigService.ensureLeStokConfig(root);
            Files.createDirectories(Path.of(buildLogPath));
            buildIfNeeded(seed("lestok-frontend", root.resolve("LeStok/frontend"),
                    List.of("npm", "install"),
                    List.of("npm", "run", "build"),
                    List.of("package.json", "package-lock.json", "src", "index.html", "vite.config.ts", "vite.config.js"),
                    List.of("dist/index.html")));
            buildIfNeeded(seed("groundnet", root.resolve("MyGame-main"),
                    List.of("cmake", "-S", ".", "-B", "build"),
                    List.of("cmake", "--build", "build", "-j2"),
                    List.of("CMakeLists.txt", "src", "include", "lua", "web"),
                    List.of("build/groundnet")));
            buildIfNeeded(seed("raft-kv", root.resolve("MyGameKvDev"),
                    List.of("cmake", "-S", ".", "-B", "build"),
                    List.of("cmake", "--build", "build", "-j2"),
                    List.of("CMakeLists.txt", "src", "example", "http_bridge", "frontend"),
                    List.of("bin/raftCoreRun", "bin/archive_http_bridge")));
        } catch (IOException e) {
            throw new IllegalStateException("种子项目自动构建失败: " + e.getMessage(), e);
        }
    }

    private SeedBuild seed(String name, Path workDir, List<String> configureCommand, List<String> buildCommand,
                           List<String> sourcePaths, List<String> outputPaths) {
        return new SeedBuild(name, workDir.toAbsolutePath().normalize(), configureCommand, buildCommand, sourcePaths, outputPaths);
    }

    private void buildIfNeeded(SeedBuild seed) throws IOException {
        if (!Files.isDirectory(seed.workDir())) {
            throw new IllegalStateException("种子项目目录不存在: " + seed.workDir());
        }
        if (!forceBuild && !needsBuild(seed)) {
            log.info("种子项目{}已是最新，跳过构建", seed.name());
            return;
        }

        log.info("开始构建种子项目{}，目录={}", seed.name(), seed.workDir());
        resetStaleCmakeBuild(seed);
        runCommand(seed, seed.configureCommand(), "configure");
        runCommand(seed, seed.buildCommand(), "build");
        validateOutputs(seed);
        log.info("种子项目{}构建完成", seed.name());
    }

    private void resetStaleCmakeBuild(SeedBuild seed) throws IOException {
        if (seed.configureCommand().isEmpty() || !"cmake".equals(seed.configureCommand().get(0))) {
            return;
        }
        Path cache = seed.workDir().resolve("build/CMakeCache.txt").normalize();
        if (!Files.exists(cache)) {
            return;
        }
        String content = Files.readString(cache);
        if (content.contains(seed.workDir().toString())) {
            return;
        }
        Path buildDir = seed.workDir().resolve("build").normalize();
        log.info("种子项目{}的CMake缓存来自旧路径，清理build目录后重新配置", seed.name());
        deleteRecursively(buildDir);
    }

    private void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            List<Path> paths = stream.sorted(Comparator.reverseOrder()).toList();
            for (Path item : paths) {
                Files.deleteIfExists(item);
            }
        }
    }

    private boolean needsBuild(SeedBuild seed) throws IOException {
        Instant oldestOutput = null;
        for (String output : seed.outputPaths()) {
            Path outputPath = seed.workDir().resolve(output).normalize();
            if (!Files.exists(outputPath)) {
                return true;
            }
            Instant modified = Files.getLastModifiedTime(outputPath).toInstant();
            if (oldestOutput == null || modified.isBefore(oldestOutput)) {
                oldestOutput = modified;
            }
        }
        if (oldestOutput == null) {
            return true;
        }
        for (String source : seed.sourcePaths()) {
            Path sourcePath = seed.workDir().resolve(source).normalize();
            if (Files.exists(sourcePath) && newestModified(sourcePath).isAfter(oldestOutput)) {
                return true;
            }
        }
        return false;
    }

    private Instant newestModified(Path path) throws IOException {
        if (Files.isRegularFile(path)) {
            return Files.getLastModifiedTime(path).toInstant();
        }
        try (Stream<Path> stream = Files.walk(path)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(this::isRelevantSourceFile)
                    .map(this::lastModified)
                    .max(Instant::compareTo)
                    .orElse(Instant.EPOCH);
        }
    }

    private boolean isRelevantSourceFile(Path path) {
        String value = path.toString();
        return !value.contains("/node_modules/")
                && !value.contains("/dist/")
                && !value.contains("/build/")
                && !value.contains("/bin/")
                && !value.contains("/.venv/")
                && !value.contains("/.pytest_cache/");
    }

    private Instant lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException e) {
            return Instant.EPOCH;
        }
    }

    private void runCommand(SeedBuild seed, List<String> command, String phase) throws IOException {
        Path logFile = Path.of(buildLogPath).resolve(seed.name() + "-" + phase + ".log").toAbsolutePath().normalize();
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(seed.workDir().toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        try {
            Process process = builder.start();
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("种子项目" + seed.name() + "构建超时，阶段=" + phase + "，日志=" + logFile);
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("种子项目" + seed.name() + "构建失败，阶段=" + phase + "，退出码="
                        + process.exitValue() + "，日志=" + logFile);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("种子项目" + seed.name() + "构建被中断，阶段=" + phase, e);
        }
    }

    private void validateOutputs(SeedBuild seed) {
        for (String output : seed.outputPaths()) {
            Path outputPath = seed.workDir().resolve(output).normalize();
            if (!Files.exists(outputPath)) {
                throw new IllegalStateException("种子项目" + seed.name() + "构建后缺少产物: " + outputPath);
            }
        }
    }

    private record SeedBuild(String name, Path workDir, List<String> configureCommand, List<String> buildCommand,
                             List<String> sourcePaths, List<String> outputPaths) {
    }
}
