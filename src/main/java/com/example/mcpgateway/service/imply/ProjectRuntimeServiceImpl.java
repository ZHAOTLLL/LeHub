package com.example.mcpgateway.service.imply;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.service.ProjectRuntimeService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@Order(40)
@RequiredArgsConstructor
public class ProjectRuntimeServiceImpl implements ProjectRuntimeService, ApplicationRunner {

    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_STARTING = "STARTING";
    private static final String STATUS_STOPPED = "STOPPED";
    private static final String STATUS_FAILED = "FAILED";

    private final WorkProjectMapper workProjectMapper;
    private final Map<String, RuntimeHandle> handles = new ConcurrentHashMap<>();

    @Value("${app.seed-projects.source-path:src/main/resources/vibecoding-seed-works}")
    private String seedProjectsPath;

    @Value("${app.project-runtime.auto-start-seeds:true}")
    private boolean autoStartSeeds;

    @Value("${app.project-runtime.log-path:data/project-runtime-logs}")
    private String logPath;

    @Value("${app.project-runtime.public-host:127.0.0.1}")
    private String publicHost;

    @Value("${app.project-runtime.bind-host:127.0.0.1}")
    private String bindHost;

    @Override
    public void run(ApplicationArguments args) {
        if (autoStartSeeds) {
            prewarmSeedProjects();
        }
    }

    @Override
    public void prewarmSeedProjects() {
        seedProjects().forEach(project -> {
            try {
                start(project.getWorkId());
            } catch (Exception e) {
                log.warn("种子项目预热失败，workId={}, key={}", project.getWorkId(), project.getProjectKey(), e);
            }
        });
    }

    @Override
    public Map<String, Object> start(Long workId) {
        WorkProject project = requireProject(workId);
        if (!"SEED".equalsIgnoreCase(project.getSourceType())) {
            return runtimeResult(project, STATUS_STOPPED, "用户上传项目暂未开放服务端自动运行，请使用静态入口或后续 Docker Runner。");
        }

        SeedRuntimeSpec spec = specFor(project);
        if (spec == null) {
            return runtimeResult(project, STATUS_STOPPED, "没有可启动的种子运行配置");
        }
        if (portsReady(project, spec)) {
            RuntimeHandle running = handles.computeIfAbsent(project.getProjectKey(), key -> RuntimeHandle.running(project, spec));
            running.status = STATUS_RUNNING;
            running.message = "端口已可用，视为运行中";
            running.lastAccessTime = LocalDateTime.now();
            return running.toMap();
        }

        RuntimeHandle existing = handles.get(project.getProjectKey());
        if (existing != null && existing.isAlive()) {
            if (portsReady(project, spec)) {
                existing.status = STATUS_RUNNING;
                existing.lastAccessTime = LocalDateTime.now();
                return existing.toMap();
            }
            stopProcesses(existing);
            handles.remove(project.getProjectKey());
        }

        RuntimeHandle handle = RuntimeHandle.starting(project, spec);
        handles.put(project.getProjectKey(), handle);
        try {
            Files.createDirectories(Path.of(logPath));
            for (ProcessCommand command : spec.commands()) {
                startProcess(project, command, handle);
                if (command.waitAfterSeconds() > 0) {
                    TimeUnit.SECONDS.sleep(command.waitAfterSeconds());
                }
            }
            if (waitForPorts(project, spec, spec.startupTimeoutSeconds())) {
                handle.status = STATUS_RUNNING;
                handle.message = "启动完成";
                if ("raft-battlefield-ledger".equals(project.getProjectKey())) {
                    triggerRaftWorldInit(spec.url(), handle);
                }
            } else {
                handle.status = STATUS_FAILED;
                handle.message = "启动超时，请查看运行日志";
            }
        } catch (Exception e) {
            handle.status = STATUS_FAILED;
            handle.message = e.getMessage();
            log.warn("启动项目运行实例失败，workId={}, key={}", workId, project.getProjectKey(), e);
        }
        handle.lastAccessTime = LocalDateTime.now();
        return handle.toMap();
    }

    @Override
    public Map<String, Object> stop(Long workId) {
        WorkProject project = requireProject(workId);
        RuntimeHandle handle = handles.get(project.getProjectKey());
        if (handle == null) {
            return runtimeResult(project, STATUS_STOPPED, "运行实例不存在");
        }
        handle.processes.forEach(process -> {
            if (process.isAlive()) {
                process.destroy();
                try {
                    if (!process.waitFor(3, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    process.destroyForcibly();
                }
            }
        });
        handle.status = STATUS_STOPPED;
        handle.message = "已停止";
        return handle.toMap();
    }

    private void stopProcesses(RuntimeHandle handle) {
        handle.processes.forEach(process -> {
            if (!process.isAlive()) {
                return;
            }
            process.destroy();
            try {
                if (!process.waitFor(3, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        });
    }

    @Override
    public Map<String, Object> status(Long workId) {
        WorkProject project = requireProject(workId);
        SeedRuntimeSpec spec = specFor(project);
        RuntimeHandle handle = handles.get(project.getProjectKey());
        if (spec != null && portsReady(project, spec)) {
            if (handle == null) {
                handle = RuntimeHandle.running(project, spec);
                handles.put(project.getProjectKey(), handle);
            }
            handle.status = STATUS_RUNNING;
            handle.message = "端口健康";
            return handle.toMap();
        }
        if (handle == null) {
            return runtimeResult(project, STATUS_STOPPED, "未运行");
        }
        if (handle.isAlive()) {
            handle.status = STATUS_STARTING;
        } else if (STATUS_RUNNING.equals(handle.status)) {
            handle.status = STATUS_STOPPED;
        }
        return handle.toMap();
    }

    @Override
    public Map<String, Object> runtimeUrl(Long workId) {
        WorkProject project = requireProject(workId);
        String url = resolvePreviewUrl(project);
        Map<String, Object> result = new LinkedHashMap<>(status(workId));
        result.put("ready", STATUS_RUNNING.equals(result.get("status")) || "STATIC".equalsIgnoreCase(project.getRuntimeType()));
        result.put("url", url);
        return result;
    }

    @Override
    public List<Map<String, Object>> listRuntimes() {
        List<Map<String, Object>> list = new ArrayList<>();
        seedProjects().stream()
                .sorted(Comparator.comparing(WorkProject::getWorkId))
                .forEach(project -> list.add(status(project.getWorkId())));
        return list;
    }

    @Override
    public String resolvePreviewUrl(WorkProject project) {
        if (project == null) {
            return null;
        }
        SeedRuntimeSpec spec = specFor(project);
        if (spec == null) {
            return project.getPreviewUrl();
        }
        start(project.getWorkId());
        return spec.url();
    }

    @PreDestroy
    public void shutdown() {
        handles.values().forEach(handle -> handle.processes.forEach(process -> {
            if (process.isAlive()) {
                process.destroy();
            }
        }));
    }

    private void startProcess(WorkProject project, ProcessCommand command, RuntimeHandle handle) throws IOException {
        Path workDir = Path.of(seedProjectsPath).resolve(command.workDir()).toAbsolutePath().normalize();
        if (!Files.exists(workDir)) {
            throw new IOException("项目目录不存在: " + workDir);
        }
        Path logFile = Path.of(logPath).resolve(project.getProjectKey() + ".log").toAbsolutePath().normalize();
        ProcessBuilder builder = new ProcessBuilder(command.command());
        builder.directory(workDir.toFile());
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        if (command.envFile() != null && !command.envFile().isBlank()) {
            loadEnvFile(workDir.resolve(command.envFile()).normalize()).forEach(builder.environment()::put);
        }
        Process process = builder.start();
        handle.processes.add(process);
        handle.logFile = logFile.toString();
    }

    private Map<String, String> loadEnvFile(Path envPath) {
        if (envPath == null || !Files.exists(envPath)) {
            return Map.of();
        }
        Map<String, String> env = new LinkedHashMap<>();
        try (BufferedReader reader = Files.newBufferedReader(envPath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isBlank() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                    continue;
                }
                int index = trimmed.indexOf('=');
                env.put(trimmed.substring(0, index), trimmed.substring(index + 1));
            }
        } catch (IOException e) {
            log.debug("读取项目环境变量失败:{}", envPath, e);
        }
        return env;
    }

    private List<WorkProject> seedProjects() {
        return workProjectMapper.selectList(new LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getSourceType, "SEED")
                .eq(WorkProject::getDeleted, 0));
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

    private SeedRuntimeSpec specFor(WorkProject project) {
        String key = project.getProjectKey();
        if ("lestok".equals(key)) {
            String python = pythonCommand(Path.of(seedProjectsPath).resolve("LeStok/backend"));
            return new SeedRuntimeSpec(18011, publicUrl(18011), 30,
                    List.of(
                            new ProcessCommand("LeStok/backend", ".env",
                                    List.of(python, "-m", "uvicorn", "app.main:app", "--host", bindHost, "--port", "18001"), 1),
                            new ProcessCommand("LeStok/frontend", null,
                                    List.of("python3", "-m", "http.server", "18011", "--bind", bindHost, "-d", "dist"), 0)
                    ));
        }
        if ("groundnet".equals(key)) {
            return new SeedRuntimeSpec(8765, publicUrl(8765), 10,
                    List.of(new ProcessCommand("MyGame-main", ".env.local",
                            List.of("./build/groundnet", "lua", "web"), 0)));
        }
        if ("raft-battlefield-ledger".equals(key)) {
            return new SeedRuntimeSpec(18003, publicUrl(18003), 60,
                    List.of(
                            new ProcessCommand("MyGameKvDev", ".env.local",
                                    List.of("./bin/raftCoreRun", "-n", "5", "-f", "test.conf"), 20),
                            new ProcessCommand("MyGameKvDev", ".env.local",
                                    List.of("./bin/archive_http_bridge", "-c", "test.conf", "-p", "18003"), 0)
                    ));
        }
        return null;
    }

    private String pythonCommand(Path backendPath) {
        Path venvPython = backendPath.resolve(".venv/bin/python").toAbsolutePath().normalize();
        if (Files.exists(venvPython)) {
            return venvPython.toString();
        }
        return "python3";
    }

    private String publicUrl(int port) {
        return "http://" + publicHost + ":" + port + "/";
    }

    private boolean waitForPort(int port, int timeoutSeconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            if (isPortOpen(port)) {
                return true;
            }
            TimeUnit.MILLISECONDS.sleep(500);
        }
        return false;
    }

    private boolean waitForPorts(WorkProject project, SeedRuntimeSpec spec, int timeoutSeconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < deadline) {
            if (portsReady(project, spec)) {
                return true;
            }
            TimeUnit.MILLISECONDS.sleep(500);
        }
        return false;
    }

    private boolean portsReady(WorkProject project, SeedRuntimeSpec spec) {
        if (project == null || spec == null) {
            return false;
        }
        if ("lestok".equals(project.getProjectKey())) {
            return isPortOpen(18001)
                    && httpOk("http://127.0.0.1:18001/api/v1/system/status")
                    && (!lestokShouldUseArk() || httpContains("http://127.0.0.1:18001/api/v1/system/status", "\"llm_provider\":\"ark\""))
                    && isPortOpen(spec.port());
        }
        if ("groundnet".equals(project.getProjectKey())) {
            return isPortOpen(spec.port()) && httpOk("http://127.0.0.1:" + spec.port() + "/");
        }
        if ("raft-battlefield-ledger".equals(project.getProjectKey())) {
            return isPortOpen(spec.port()) && httpOk("http://127.0.0.1:" + spec.port() + "/api/nodes");
        }
        return isPortOpen(spec.port());
    }

    private boolean httpOk(String url) {
        try {
            HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(500);
            connection.setReadTimeout(1000);
            int code = connection.getResponseCode();
            return code >= 200 && code < 400;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean httpContains(String url, String expected) {
        try {
            HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(500);
            connection.setReadTimeout(1000);
            int code = connection.getResponseCode();
            if (code < 200 || code >= 400) {
                return false;
            }
            try (BufferedReader reader = new BufferedReader(new java.io.InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String body = reader.lines().reduce("", String::concat);
                return body.contains(expected);
            }
        } catch (Exception e) {
            return false;
        }
    }

    private boolean lestokShouldUseArk() {
        Path envPath = Path.of(seedProjectsPath).resolve("LeStok/backend/.env").toAbsolutePath().normalize();
        Map<String, String> env = loadEnvFile(envPath);
        String apiKey = Optional.ofNullable(env.get("ARK_API_KEY")).orElse(env.get("VOLCENGINE_API_KEY"));
        return apiKey != null && !apiKey.isBlank();
    }

    private void triggerRaftWorldInit(String baseUrl, RuntimeHandle handle) {
        try {
            HttpURLConnection connection = (HttpURLConnection) URI.create(baseUrl + "api/init_world").toURL().openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(1000);
            connection.setReadTimeout(2000);
            int code = connection.getResponseCode();
            if (code >= 200 && code < 300) {
                handle.message = "启动完成，世界初始化已触发";
            } else {
                handle.message = "启动完成，世界初始化请手动检查";
            }
        } catch (Exception e) {
            handle.message = "启动完成，世界初始化请手动检查";
            log.info("触发Raft世界初始化失败，url={}", baseUrl, e);
        }
    }

    private boolean isPortOpen(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 300);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private Map<String, Object> runtimeResult(WorkProject project, String status, String message) {
        SeedRuntimeSpec spec = specFor(project);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("workId", project.getWorkId());
        result.put("projectKey", project.getProjectKey());
        result.put("runtimeType", project.getRuntimeType());
        result.put("sourceType", project.getSourceType());
        result.put("status", status);
        result.put("message", message);
        result.put("url", spec == null ? project.getPreviewUrl() : spec.url());
        result.put("port", spec == null ? null : spec.port());
        result.put("pinned", "SEED".equalsIgnoreCase(project.getSourceType()));
        result.put("updatedAt", LocalDateTime.now());
        return result;
    }

    private record SeedRuntimeSpec(int port, String url, int startupTimeoutSeconds, List<ProcessCommand> commands) {
    }

    private record ProcessCommand(String workDir, String envFile, List<String> command, int waitAfterSeconds) {
    }

    private static class RuntimeHandle {
        private final Long workId;
        private final String projectKey;
        private final String runtimeType;
        private final String sourceType;
        private final int port;
        private final String url;
        private final List<Process> processes = new ArrayList<>();
        private String status;
        private String message;
        private String logFile;
        private LocalDateTime startedAt;
        private LocalDateTime lastAccessTime;

        static RuntimeHandle starting(WorkProject project, SeedRuntimeSpec spec) {
            RuntimeHandle handle = new RuntimeHandle(project, spec);
            handle.status = STATUS_STARTING;
            handle.message = "正在启动";
            handle.startedAt = LocalDateTime.now();
            handle.lastAccessTime = handle.startedAt;
            return handle;
        }

        static RuntimeHandle running(WorkProject project, SeedRuntimeSpec spec) {
            RuntimeHandle handle = new RuntimeHandle(project, spec);
            handle.status = STATUS_RUNNING;
            handle.message = "运行中";
            handle.startedAt = LocalDateTime.now();
            handle.lastAccessTime = handle.startedAt;
            return handle;
        }

        RuntimeHandle(WorkProject project, SeedRuntimeSpec spec) {
            this.workId = project.getWorkId();
            this.projectKey = project.getProjectKey();
            this.runtimeType = project.getRuntimeType();
            this.sourceType = project.getSourceType();
            this.port = spec.port();
            this.url = spec.url();
        }

        boolean isAlive() {
            return processes.stream().anyMatch(Process::isAlive);
        }

        Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("workId", workId);
            result.put("projectKey", projectKey);
            result.put("runtimeType", runtimeType);
            result.put("sourceType", sourceType);
            result.put("status", status);
            result.put("message", message);
            result.put("url", url);
            result.put("port", port);
            result.put("pinned", "SEED".equalsIgnoreCase(sourceType));
            result.put("processCount", processes.size());
            result.put("logFile", logFile);
            result.put("startedAt", startedAt);
            result.put("lastAccessTime", lastAccessTime);
            return result;
        }
    }
}
