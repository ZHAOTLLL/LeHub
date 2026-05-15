# 05. 项目上传与运行体验

## 模块目标

让作品不仅能展示图片和文字，还可以关联一个“可体验项目”。静态项目可以直接托管，可信种子项目可以在平台启动后预热运行。

## 用户需求

- 用户上传完整 ZIP 项目包。
- 平台识别项目类型和入口文件。
- 如果是纯静态或已构建前端，可以直接 iframe 体验。
- 如果是 FastAPI / C++ / 全栈项目，需要保存运行元信息。
- 管理员精选和 TopN 项目可以常驻运行。
- 默认三个种子项目启动后可直接体验。

## 当前接口

- `POST /api/projects/upload`
- `POST /api/projects/{workId}/runtime/start`
- `POST /api/projects/{workId}/runtime/stop`
- `GET /api/projects/{workId}/runtime/status`
- `GET /api/projects/{workId}/runtime/url`
- `GET /api/works/{id}/preview`
- `GET /api/admin/project-runtimes`

## 主要代码

- `ProjectController`
- `ProjectServiceImpl`
- `ProjectRuntimeServiceImpl`
- `InteractionServiceImpl#preview`
- `WorkProjectMapper`
- `WebConfig`
- `ElasticsearchSeedConfig`

## 数据表

- `work_project`
- `work`
- `file_info`

## 入口识别

上传 ZIP 后，平台探测入口文件。当前建议顺序：

- `dist/index.html`
- `build/index.html`
- `index.html`
- `frontend/dist/index.html`
- `frontend/index.html`
- `web/index.html`

识别出的入口写入 `work_project.entry_path`，预览 URL 写入 `preview_url` 和 `open_url`。

## 项目类型

当前概念上支持：

- `STATIC`：纯静态项目，直接托管。
- `NODE_FRONTEND`：前端项目，构建后按静态项目托管。
- `FASTAPI_FULLSTACK`：Python FastAPI + 前端。
- `CPP_FULLSTACK`：C++ 后端 + 前端。

用户上传项目当前只应直接开放静态体验。后端项目只能保存元信息，不能直接运行不可信代码。

## 种子项目运行

`ProjectRuntimeServiceImpl` 当前对可信种子项目做本地预热：

- LeStok：FastAPI 后端 `18001`，前端静态服务 `18011`
- Groundnet：C++ 游戏服务 `8765`
- Raft：C++ Raft 桥服务 `18003`

启动流程：

```text
Spring Boot ApplicationRunner
  -> ProjectRuntimeServiceImpl.prewarmSeedProjects
  -> 查询 source_type=SEED 的 work_project
  -> 根据 project_key 获取 SeedRuntimeSpec
  -> 启动子进程
  -> 等待端口可用
  -> preview 返回真实运行 URL
```

## 前端预览窗口

详情弹窗调用：

```text
GET /api/works/{id}/preview
```

后端返回：

```json
{
  "workId": 10101,
  "title": "LeStok 股票研究 Copilot",
  "type": "FASTAPI_FULLSTACK",
  "previewUrl": "http://127.0.0.1:18011/",
  "openUrl": "http://127.0.0.1:18011/"
}
```

前端把 `previewUrl` 放进 iframe，`openUrl` 用于新窗口打开。

## 当前边界

- 种子项目是本机进程，不是 Docker 沙箱。
- 用户上传后端项目不能自动运行。
- 没有统一平台代理，部分种子项目直接暴露本地端口。
- 没有运行实例表，当前运行状态主要在内存 handle。
- 没有资源配额、CPU/内存限制、超时回收。

## AI 续写注意事项

- 用户上传代码不能直接 `ProcessBuilder` 启动。
- 运行态 URL 后续应收敛到 `/api/project-proxy/{projectKey}/...`，避免跨域和端口暴露。
- 常驻项目需要数据库字段记录 pinned、plan、quota。
- 停止运行实例时要清理子进程树，不只是父进程。

## 后续任务

- Docker Runner：每个项目构建镜像，容器内运行。
- 反向代理：平台代理到容器端口。
- 运行实例表：`project_runtime_instance`。
- 运行日志表：`project_runtime_log`。
- 资源配额：CPU、内存、并发、运行时长。
- 付费常驻：购买常驻时长或更高资源档位。

