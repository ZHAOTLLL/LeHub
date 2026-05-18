# 17. 面试专题：可运行作品展示

## 简历对应描述

设计 `work_project` 项目元信息表和 `ProjectRuntimeService` 运行服务，启动时预热可信种子项目，返回真实运行 URL，并通过 iframe 或新窗口打开方式实现在线体验。

## 需求目标

普通内容平台只能看图文，但 Vibe Coding 平台的重点是“作品可以体验”。因此需要支持：

- 作品和项目元信息关联。
- 静态项目可以直接托管访问。
- 可信种子项目可以启动真实后端实例。
- 详情页点击预览后返回可访问 URL。
- 用户上传项目先生成静态预览和运行元信息，后续可接沙箱 Runner。

## 核心代码路径

- `WorkProject`
- `WorkProjectMapper`
- `ProjectRuntimeService`
- `ProjectRuntimeServiceImpl`
- `InteractionServiceImpl.preview`
- `ProjectServiceImpl`
- `ElasticsearchSeedConfig`
- `WebConfig`

## work_project 元信息设计

`WorkProject` 主要字段：

```java
public class WorkProject extends BaseEntity {
    private Long workId;              // 关联 work 表，一条作品对应一个项目元信息
    private String projectKey;        // 项目唯一 key，用于 URL、运行实例 map、日志文件命名
    private String projectName;       // 项目名，展示和管理用
    private String sourceType;        // SEED=可信种子项目，UPLOAD=用户上传项目
    private String runtimeType;       // STATIC/NODE_FRONTEND/FASTAPI_FULLSTACK/CPP_FULLSTACK
    private String storagePath;       // 项目存储位置，可以是 classpath 或本地目录
    private String entryPath;         // 入口文件，例如 index.html
    private String previewUrl;        // iframe 预览地址
    private String openUrl;           // 新窗口打开地址
    private String backendCommand;    // 后端启动命令提示，供 Runner 使用
    private String frontendCommand;   // 前端启动命令提示，供 Runner 使用
    private Integer backendPort;      // 后端服务端口
    private Integer frontendPort;     // 前端服务端口
    private String status;            // READY/RUNNING/FAILED 等状态
}
```

代码备注：

- `work_project` 是 `work` 的扩展表，不是每个作品都有。
- 这样普通图文作品不会被项目运行相关字段污染。

字段解释：

- `workId`：关联作品。
- `projectKey`：项目唯一标识，用于资源路径和运行实例 key。
- `sourceType`：`SEED` 或 `UPLOAD`。
- `runtimeType`：`STATIC`、`NODE_FRONTEND`、`FASTAPI_FULLSTACK`、`CPP_FULLSTACK`。
- `storagePath/entryPath`：项目存储位置和入口文件。
- `previewUrl/openUrl`：前端预览和新窗口打开地址。
- `backendCommand/frontendCommand`：后续 Runner 可使用的启动命令提示。
- `backendPort/frontendPort`：运行服务端口提示。

## 种子项目写入

`ElasticsearchSeedConfig.upsertSeedProjects` 写入三个可信种子项目：

```java
upsertSeedProject(10101L, "lestok", "LeStok 股票研究 Copilot",
        "FASTAPI_FULLSTACK",                         // 运行类型：FastAPI 后端 + 前端
        "LeStok/frontend/dist", "index.html",        // 静态入口位置
        "/api/seed-projects/LeStok/frontend/dist/index.html", // 默认预览 URL
        "cd backend && uvicorn app.main:app --host 0.0.0.0 --port ${PORT}", // 后端启动提示
        "cd frontend && npm install && npm run dev -- --host 0.0.0.0 --port ${PORT}", // 前端启动提示
        8000, 5173);                                  // 后端/前端默认端口

upsertSeedProject(10102L, "groundnet", "Groundnet 游戏服务器 Demo",
        "CPP_FULLSTACK",
        "MyGame-main/web", "index.html",
        "/api/seed-projects/MyGame-main/web/index.html",
        "cmake -S . -B build && cmake --build build -j2 && ./build/groundnet lua web",
        null, 8765, null);

upsertSeedProject(10103L, "raft-battlefield-ledger", "Raft 大战场档案账本",
        "CPP_FULLSTACK",
        "MyGameKvDev/frontend", "index.html",
        "/api/seed-projects/MyGameKvDev/frontend/index.html",
        "cmake -S . -B build && cmake --build build -j2 && ./bin/archive_http_bridge -s frontend/index.html",
        null, 8765, null);
```

代码备注：

- 这段不是启动项目，而是把“项目元信息”写入数据库。
- 真正启动项目的是 `ProjectRuntimeServiceImpl.specFor/start`。
- 这里保存的命令更多是说明和后续 Runner 的提示。

这里 `sourceType=SEED` 很重要：只有可信种子项目才允许由平台自动启动。

## 静态资源映射

`WebConfig` 映射两类资源：

```java
registry.addResourceHandler("/project-assets/**")
        .addResourceLocations("file:" + Paths.get(projectStoragePath).toAbsolutePath().normalize() + "/");

registry.addResourceHandler("/seed-projects/**")
        .addResourceLocations("classpath:/vibecoding-seed-works/");
```

代码备注：

- 第一段映射用户上传项目，文件在服务器磁盘上。
- 第二段映射种子项目，文件打包在 Spring Boot resources 里。
- `classpath:` 表示从 jar 包或 `target/classes` 里找资源。

含义：

- `/project-assets/**`：用户上传项目解压后的静态资源。
- `/seed-projects/**`：打包在 resources 里的种子项目资源。

由于应用设置了 context path `/api`，浏览器访问时路径通常是：

```text
/api/project-assets/{projectKey}/...
/api/seed-projects/...
```

## 预览接口流程

详情页点击预览时调用：

```text
GET /api/works/{id}/preview
```

`InteractionServiceImpl.preview`：

```java
public PreviewVO preview(Long workId) {
    // 1. 先确认作品存在且可见。
    Work work = requireWork(workId);
    // 2. 查这个作品有没有关联项目元信息。
    WorkProject project = workProjectMapper.selectOne(
        new LambdaQueryWrapper<WorkProject>()
            .eq(WorkProject::getWorkId, workId)
            .eq(WorkProject::getDeleted, 0)
            .last("LIMIT 1"));

    if (project != null) {
        // 3. 有项目：交给运行服务解析真实预览 URL。
        String previewUrl = projectRuntimeService.resolvePreviewUrl(project);
        return new PreviewVO(work.getId(), work.getTitle(),
                project.getRuntimeType(), previewUrl, previewUrl);
    }

    // 4. 没项目：走普通作品预览页。
    String path = "/api/previews/work-preview.html?id=" + work.getId();
    return new PreviewVO(work.getId(), work.getTitle(), "html", path, path);
}
```

代码备注：

- 预览接口并不关心项目怎么启动，只负责返回前端能打开的 URL。
- 项目启动细节封装在 `ProjectRuntimeService` 里。

如果作品有关联项目，就交给 `ProjectRuntimeService` 解析真实 URL；否则返回通用静态预览页。

## 运行服务核心设计

`ProjectRuntimeServiceImpl` 关键成员：

```java
private final WorkProjectMapper workProjectMapper; // 查 work_project 表
private final Map<String, RuntimeHandle> handles = new ConcurrentHashMap<>(); // 记录已启动进程

@Value("${app.seed-projects.source-path:src/main/resources/vibecoding-seed-works}")
private String seedProjectsPath; // 种子项目源码/产物所在目录

@Value("${app.project-runtime.auto-start-seeds:true}")
private boolean autoStartSeeds;  // 是否在 Spring Boot 启动后自动启动种子项目

@Value("${app.project-runtime.log-path:data/project-runtime-logs}")
private String logPath;          // 子进程日志输出目录

@Value("${app.project-runtime.public-host:127.0.0.1}")
private String publicHost;       // 返回给浏览器访问的 host

@Value("${app.project-runtime.bind-host:127.0.0.1}")
private String bindHost;         // 子进程监听的 host
```

关键点：

- `handles` 保存当前运行实例，避免重复启动。
- `publicHost` 是返回给浏览器访问的地址。
- `bindHost` 是进程监听地址，Docker 模式一般是 `0.0.0.0`。
- `autoStartSeeds=true` 时应用启动后预热可信种子项目。

## 应用启动预热

`ProjectRuntimeServiceImpl` 实现 `ApplicationRunner`：

```java
public void run(ApplicationArguments args) {
    // Spring Boot 启动完成后会调用 run。
    if (autoStartSeeds) {
        // 配置开启时，自动预热可信种子项目。
        prewarmSeedProjects();
    }
}

public void prewarmSeedProjects() {
    // 查出所有 sourceType=SEED 的项目。
    seedProjects().forEach(project -> {
        try {
            // 对每个种子项目调用 start。
            start(project.getWorkId());
        } catch (Exception e) {
            // 单个种子启动失败不影响整个 Spring Boot 应用启动。
            log.warn("种子项目预热失败，workId={}, key={}", project.getWorkId(), project.getProjectKey(), e);
        }
    });
}
```

代码备注：

- 这里选择“失败只打日志”，是为了避免某个 C++/Python 种子项目异常导致整个平台启动失败。
- 预热是体验优化，不是平台核心依赖。

这样用户第一次点击时不需要等待冷启动。

## 启动命令规格

内部 record：

```java
private record SeedRuntimeSpec(
        int port,                         // 对外主要访问端口
        String url,                        // 返回给前端的访问 URL
        int startupTimeoutSeconds,         // 启动最多等待多久
        List<ProcessCommand> commands      // 一个项目可能要启动多个进程
) {}

private record ProcessCommand(
        String workDir,        // 子进程工作目录
        String envFile,        // 需要加载的 .env 文件
        List<String> command,  // 实际执行命令
        int waitAfterSeconds   // 执行该命令后等待几秒
) {}
```

代码备注：

- `SeedRuntimeSpec` 描述“一个项目怎么运行”。
- `ProcessCommand` 描述“其中一个进程怎么启动”。
- LeStok 有后端和前端两个进程，所以 `commands` 是列表。

`specFor` 根据 `projectKey` 返回启动方式：

```java
if ("lestok".equals(key)) {
    return new SeedRuntimeSpec(18011, publicUrl(18011), 30,
            List.of(
                // 先启动 FastAPI 后端，监听 18001。
                new ProcessCommand("LeStok/backend", ".env",
                    List.of(python, "-m", "uvicorn", "app.main:app",
                        "--host", bindHost, "--port", "18001"), 1),
                // 再用 Python http.server 托管前端 dist，监听 18011。
                new ProcessCommand("LeStok/frontend", null,
                    List.of("python3", "-m", "http.server", "18011",
                        "--bind", bindHost, "-d", "dist"), 0)
            ));
}
```

代码备注：

- `publicUrl(18011)` 是给浏览器看的前端地址。
- `bindHost` 是进程监听地址；Docker 中要用 `0.0.0.0`，本地开发可以用 `127.0.0.1`。

这个设计可以表达一个项目有多个进程，例如 LeStok 同时有 FastAPI 后端和静态前端服务。

## 启动与健康检查

启动流程：

```java
public Map<String, Object> start(Long workId) {
    // 1. 根据 workId 查项目元信息。
    WorkProject project = requireProject(workId);
    if (!"SEED".equalsIgnoreCase(project.getSourceType())) {
        // 2. 用户上传项目不允许直接在服务端运行。
        return runtimeResult(project, STATUS_STOPPED,
                "用户上传项目暂未开放服务端自动运行");
    }

    // 3. 根据 projectKey 找启动规格。
    SeedRuntimeSpec spec = specFor(project);
    if (portsReady(project, spec)) {
        // 4. 如果端口已经可用，说明项目已经在跑，不重复启动。
        RuntimeHandle running = handles.computeIfAbsent(
                project.getProjectKey(), key -> RuntimeHandle.running(project, spec));
        running.status = STATUS_RUNNING;
        return running.toMap();
    }

    // 5. 记录一个 STARTING 状态的运行句柄。
    RuntimeHandle handle = RuntimeHandle.starting(project, spec);
    handles.put(project.getProjectKey(), handle);

    // 6. 按配置依次启动子进程。
    for (ProcessCommand command : spec.commands()) {
        startProcess(project, command, handle);
        TimeUnit.SECONDS.sleep(command.waitAfterSeconds());
    }

    // 7. 轮询端口，判断项目是否启动成功。
    if (waitForPorts(project, spec, spec.startupTimeoutSeconds())) {
        handle.status = STATUS_RUNNING;
        handle.message = "启动完成";
    } else {
        handle.status = STATUS_FAILED;
        handle.message = "启动超时，请查看运行日志";
    }
    return handle.toMap();
}
```

代码备注：

- `handles` 是内存状态，保存当前 JVM 启动过哪些子进程。
- 真正启动子进程的地方是 `startProcess`，它内部使用 `ProcessBuilder`。
- 端口探测通过后，才认为项目可访问。

健康检查是端口探测：

```java
private boolean isPortOpen(int port) {
    try (Socket socket = new Socket()) {
        // 尝试连接本机指定端口，300ms 连上就认为端口可用。
        socket.connect(new InetSocketAddress("127.0.0.1", port), 300);
        return true;
    } catch (IOException e) {
        // 连接失败说明服务还没起来或已经挂了。
        return false;
    }
}
```

代码备注：

- 这是最简单的健康检查，只能证明端口可连接。
- 更严格的生产健康检查应请求 `/health` 之类的 HTTP endpoint。

## iframe / 新窗口体验

接口返回 `PreviewVO`：

```java
public record PreviewVO(
        Long workId,        // 作品 ID
        String title,       // 作品标题
        String runtimeType, // 运行类型，前端可以据此展示标签
        String previewUrl,  // iframe 加载地址
        String openUrl      // 新窗口打开地址
) {}
```

代码备注：

- `previewUrl` 和 `openUrl` 当前多数情况下相同。
- 以后如果 iframe 需要代理地址，新窗口需要原始地址，可以把这两个字段拆开使用。

前端可以：

- 在详情弹窗里用 iframe 加载 `previewUrl`。
- 用户点击“打开”时用新窗口打开 `openUrl`。

这使“作品卡片 -> 详情 -> 可交互体验”形成闭环。

## 面试介绍话术

可以这样说：

> 我为可运行作品单独设计了 `work_project` 表，把作品和项目包元信息解耦。普通作品只走 `work` 表，可体验项目会额外记录 `projectKey`、运行类型、入口路径、预览 URL、启动命令和端口。预览接口会先查 `work_project`，如果是项目作品，就调用 `ProjectRuntimeService` 返回真实运行 URL。可信种子项目在 Spring Boot 启动后会自动预热，用 `ProcessBuilder` 启动后端或前端进程，并通过端口探测确认可用；用户上传项目目前只做静态预览和运行元信息保存，后续应该接 Docker Runner 沙箱。

## 可能被拷打的问题

### 为什么要单独建 work_project 表，不直接把字段放 work 表？

因为不是所有作品都是可运行项目。`work` 是内容主表，`work_project` 是可体验项目的扩展信息。拆表后普通作品更干净，项目能力也更容易扩展。

### 为什么只自动运行 SEED 项目？

SEED 项目是可信代码，平台知道启动命令和资源消耗。用户上传项目是不可信代码，直接运行有安全风险，必须进入沙箱后才能开放自动运行。

### 用 ProcessBuilder 有什么问题？

`ProcessBuilder` 适合本地演示可信项目，但隔离性弱，不能限制 CPU、内存和文件访问。生产环境应该用 Docker、Kubernetes Job 或 Firecracker 等沙箱技术。

### 怎么避免每次点击都重新启动？

用 `handles` 保存运行实例，并在启动前先检查端口是否可用。如果端口已经可用，就认为实例正在运行，直接返回 URL。

### Docker 模式下为什么要区分 publicHost 和 bindHost？

`bindHost` 是进程监听地址，容器里要绑定 `0.0.0.0` 才能映射到宿主机；`publicHost` 是返回给浏览器的地址，通常是 `localhost` 或服务器域名。

### 如果项目越来越多，全部常驻会不会撑爆服务器？

会。所以现实方案是：静态项目直接托管；管理员精选和 TopN 项目常驻；普通动态项目按需启动、空闲回收；付费项目可以购买常驻资源；底层用容器集群做资源隔离和调度。
