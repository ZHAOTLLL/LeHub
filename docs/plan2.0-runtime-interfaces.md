# Vibe Coding Plan 2.0：运行时接口设计

更新时间：2026-05-14

## 1. 数据模型建议

### project_deployment

记录构建/部署结果。

字段建议：

- `id`
- `work_id`
- `project_id`
- `version`
- `source_archive`
- `runtime_type`
- `image_name`
- `artifact_path`
- `entry_url`
- `status`
- `build_log_path`
- `error_message`
- `create_time`
- `update_time`

### project_runtime_instance

记录正在运行或最近运行过的实例。

字段建议：

- `id`
- `work_id`
- `project_id`
- `deployment_id`
- `instance_key`
- `runner_type`
- `process_id`
- `container_id`
- `host`
- `internal_port`
- `external_port`
- `proxy_path`
- `status`
- `health_status`
- `cpu_limit`
- `memory_limit`
- `last_access_time`
- `started_time`
- `stopped_time`
- `error_message`

### project_runtime_log

记录运行事件，而不是保存全部 stdout。

字段建议：

- `id`
- `runtime_instance_id`
- `work_id`
- `level`
- `message`
- `create_time`

完整日志建议落文件或对象存储，接口只 tail。

### project_residency_plan

记录用户付费常驻套餐。

字段建议：

- `id`
- `user_id`
- `plan_type`
- `max_resident_projects`
- `cpu_quota`
- `memory_quota`
- `expire_time`
- `status`

### project_residency

记录某个作品是否常驻。

字段建议：

- `id`
- `work_id`
- `user_id`
- `source`
- `priority`
- `start_time`
- `end_time`
- `status`

`source` 可取值：`SEED`、`ADMIN_FEATURED`、`TOP_N`、`PAID`。

## 2. 用户侧接口

### POST /api/projects/{id}/deploy

创建部署任务。

请求：

```json
{
  "version": "latest",
  "force": false
}
```

响应：

```json
{
  "deploymentId": 1,
  "status": "PENDING"
}
```

### GET /api/projects/{id}/deployments/latest

查询最近部署。

响应：

```json
{
  "deploymentId": 1,
  "status": "READY",
  "runtimeType": "FASTAPI_FULLSTACK",
  "entryUrl": "/api/project-runtime/lestok/",
  "errorMessage": null
}
```

### POST /api/projects/{id}/runtime/start

启动实例。

请求：

```json
{
  "reason": "USER_OPEN_PREVIEW"
}
```

响应：

```json
{
  "runtimeId": 1,
  "status": "STARTING",
  "estimatedSeconds": 8
}
```

### POST /api/projects/{id}/runtime/stop

停止实例。

请求：

```json
{
  "reason": "AUTHOR_STOP"
}
```

响应：

```json
{
  "runtimeId": 1,
  "status": "STOPPING"
}
```

### GET /api/projects/{id}/runtime/status

查询运行状态。

响应：

```json
{
  "runtimeId": 1,
  "status": "RUNNING",
  "healthStatus": "UP",
  "url": "/api/project-runtime/lestok/",
  "lastAccessTime": "2026-05-14T14:40:00",
  "cpuLimit": "0.5",
  "memoryLimit": "512m"
}
```

### GET /api/projects/{id}/runtime/url

获取体验地址。

逻辑：

- 已运行：直接返回 URL。
- 未运行但允许唤醒：创建唤醒任务，返回等待状态。
- 构建失败：返回失败原因。

响应：

```json
{
  "ready": true,
  "url": "/api/project-runtime/lestok/",
  "status": "RUNNING"
}
```

### POST /api/projects/{id}/runtime/wakeup

唤醒休眠项目。

响应：

```json
{
  "status": "QUEUED",
  "queuePosition": 2,
  "estimatedSeconds": 20
}
```

### POST /api/projects/{id}/residency/enable

用户将项目设置为付费常驻。

请求：

```json
{
  "planId": 1
}
```

响应：

```json
{
  "workId": 10150,
  "resident": true,
  "source": "PAID",
  "status": "ACTIVE"
}
```

### DELETE /api/projects/{id}/residency

用户取消项目常驻。

响应：

```json
{
  "workId": 10150,
  "resident": false,
  "status": "CANCELLED"
}
```

### GET /api/users/me/residency-plan

查询我的常驻套餐和额度。

响应：

```json
{
  "planType": "PRO",
  "maxResidentProjects": 1,
  "usedResidentProjects": 1,
  "expireTime": "2026-06-14T00:00:00"
}
```

### GET /api/projects/{id}/runtime/logs?tail=200

作者查看运行日志。

响应：

```json
{
  "lines": [
    "Server ready on port 18002",
    "Health check OK"
  ]
}
```

## 3. 管理端接口

### GET /api/admin/project-runtimes

实例列表。

响应：

```json
{
  "items": [
    {
      "runtimeId": 1,
      "workId": 10102,
      "title": "Groundnet 游戏服务器 Demo",
      "status": "RUNNING",
      "port": 18002,
      "pinned": true,
      "lastAccessTime": "2026-05-14T14:40:00",
      "memoryUsedMb": 120
    }
  ],
  "capacity": {
    "maxRunning": 5,
    "running": 3,
    "queued": 1
  }
}
```

### POST /api/admin/projects/{id}/pin-runtime

设置常驻。

请求：

```json
{
  "pinned": true
}
```

### POST /api/admin/projects/{id}/feature-runtime

管理员设置精选常驻。

请求：

```json
{
  "featured": true,
  "priority": 100
}
```

### POST /api/admin/project-runtimes/rebalance

触发再平衡。

响应：

```json
{
  "stopped": 2,
  "started": 1,
  "message": "已按 LRU 和热度重新分配运行容量"
}
```

### POST /api/admin/project-runtimes/{id}/kill

强制终止。

请求：

```json
{
  "reason": "MEMORY_LIMIT_EXCEEDED"
}
```

## 4. 预览接口改造

现有：

- `GET /api/works/{id}/preview`

Plan 2.0 行为：

1. 查询作品是否绑定 `work_project`。
2. 如果是静态项目，直接返回静态入口。
3. 如果是运行项目，调用 `ProjectRuntimeService#getOrWakeupUrl`。
4. 返回统一结构：

```json
{
  "workId": 10102,
  "title": "Groundnet 游戏服务器 Demo",
  "type": "CPP_FULLSTACK",
  "previewUrl": "http://127.0.0.1:18002/",
  "openUrl": "http://127.0.0.1:18002/",
  "runtimeStatus": "RUNNING",
  "estimatedSeconds": 0
}
```

## 5. 错误码建议

- `PROJECT_NOT_FOUND`
- `DEPLOYMENT_NOT_READY`
- `RUNTIME_CAPACITY_FULL`
- `RUNTIME_STARTING`
- `RUNTIME_START_FAILED`
- `RUNTIME_HEALTH_CHECK_FAILED`
- `PROJECT_MANIFEST_INVALID`
- `PROJECT_RESOURCE_LIMIT_EXCEEDED`
- `PROJECT_UNSAFE_ARCHIVE`

## 6. 前端交互建议

作品详情弹窗：

- 静态项目：直接 iframe。
- 运行项目已启动：直接 iframe。
- 运行项目启动中：显示启动进度和预计等待。
- 启动失败：显示失败原因和“重试”按钮。
- 作者视角：显示运行日志入口。
- 管理员视角：显示停止、强杀、Pin 按钮。
