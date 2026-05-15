# Vibe Coding 压测结果报告

更新时间：2026-05-15

> 当前文档用于记录压测结果和面试复盘口径。  
> 本轮已完成 k6 实测。读链路、作品发布链路、项目预览链路通过；Token 秒杀和文件上传在压测中暴露出环境/数据一致性问题，结果按“未通过场景”记录，不粉饰为成功。

## 1. 压测目标

本次压测围绕 Vibe Coding 内容平台的核心后端链路展开，重点验证以下能力：

1. 作品列表、搜索、详情、热榜等读多场景的响应时间和稳定性。
2. 作品发布链路中 MySQL 事务、Outbox、Kafka、Elasticsearch 同步的写入能力。
3. Token 秒杀链路中 Redis Lua 原子扣库存、Kafka 异步落单和防重复领取能力。
4. 文件上传链路中 SHA-256 秒传、MinIO 写入和元信息落库能力。
5. 可运行作品预览接口在高频访问下的稳定性。

## 2. 压测环境

| 项目 | 配置 |
| --- | --- |
| 操作系统 | Ubuntu 22.04，Linux 6.8.0-111-generic |
| CPU | AMD Ryzen 7 7700，8 核 16 线程 |
| 内存 | 30 GiB |
| JDK | OpenJDK 21.0.10 |
| Spring Boot | 3.2.5 |
| MySQL | 本地 3306，当前环境存在 Docker MySQL 与应用实际连接库不完全一致的情况 |
| Redis | 本地 Redis 6379 |
| Elasticsearch | Docker Elasticsearch 8.13.0 |
| Kafka | 本轮 Spring Boot 以 `APP_KAFKA_ENABLED=false` 启动，Kafka 容器在线但业务未启用异步消费 |
| MinIO | Docker MinIO |
| 压测工具 | Docker 镜像 `grafana/k6:latest` |

启动命令：

```bash
docker compose up -d
mvn spring-boot:run -DskipTests
```

压测前准备用户：

```bash
mysql -uroot -proot123456 vibe_coding < perf/seed-load-users.sql
```

## 3. 场景一：作品混合读压测

### 覆盖接口

- `GET /api/works?page=1&size=20`
- `GET /api/works?keyword=Redis&page=1&size=20`
- `GET /api/works/{id}`
- `GET /api/works/hot`

### 运行命令

```bash
BASE_URL=http://127.0.0.1:8080/api \
HOT_WORK_ID=10101 \
SEARCH_KEYWORD=Redis \
k6 run perf/k6/work-read.js
```

### 结果记录

| 指标 | 结果 |
| --- | --- |
| 最大并发 | 120 VU |
| 总请求数 | 32529 |
| RPS | 191.27 req/s |
| 平均耗时 | 18.53 ms |
| p95 | 75.09 ms |
| p99 | 156.98 ms |
| 失败率 | 0.00% |

### 结果分析

本场景通过。k6 阈值全部通过：

- `http_req_failed = 0.00%`
- `p95 = 75.09 ms`
- `p99 = 156.98 ms`
- 混合读场景下列表、搜索、详情、热榜检查全部成功。

说明读链路在本地 120 VU 峰值下稳定，Redis 缓存、ES 搜索和 Redis ZSet 热榜组合可以支撑当前演示规模。

### 面试口径

可以这样说：

```text
读链路压测采用混合流量模型，覆盖列表、搜索、详情和热榜。设计上让 Elasticsearch 承担搜索查询，Redis 缓存详情页，Redis ZSet 承担热榜排序，从而避免所有读请求都打到 MySQL。
```

## 4. 场景二：作品发布压测

### 覆盖接口与链路

- `POST /api/works`
- MySQL `work` 写入
- MySQL `outbox_event` 写入
- Kafka `work-publish-topic`
- 消费端同步 Elasticsearch
- Redis ZSet 热榜同步

### 运行命令

Kafka 关闭的本地降级模式：

```bash
BASE_URL=http://127.0.0.1:8080/api \
TEST_USER_ID=1 \
RATE=10 \
DURATION=1m \
k6 run perf/k6/work-publish.js
```

Kafka 开启模式：

```bash
APP_KAFKA_ENABLED=true mvn spring-boot:run -DskipTests

BASE_URL=http://127.0.0.1:8080/api \
TEST_USER_ID=1 \
RATE=20 \
DURATION=2m \
k6 run perf/k6/work-publish.js
```

### 结果记录

| 指标 | Kafka 关闭，本地同步模式 | Kafka 开启 |
| --- | --- | --- |
| 到达率 | 10 req/s | 本轮未测 |
| 总请求数 | 601 | 本轮未测 |
| 平均耗时 | 18.16 ms | 本轮未测 |
| p95 | 16.94 ms | 本轮未测 |
| p99 | 165.60 ms | 本轮未测 |
| 失败率 | 0.00% | 本轮未测 |
| 业务检查 | 601/601 成功 | 本轮未测 |
| Outbox 状态 | Kafka 关闭时事件状态按代码置为 `SENT` | 本轮未测 |

### 验证 SQL

```sql
SELECT status, COUNT(*) FROM outbox_event GROUP BY status;
SELECT COUNT(*) FROM work WHERE title LIKE '压测作品%';
SELECT COUNT(*) FROM processed_event WHERE consumer_group = 'vibe-coding-work-publish';
```

### 结果分析

本场景通过。压测命令使用已有种子用户 `userId=6`：

```bash
TEST_USER_ID=6 RATE=10 DURATION=1m k6 run perf/k6/work-publish.js
```

压测过程中共发布 601 条作品，业务检查全部通过。通过搜索接口可以查到压测作品，说明 MySQL 写入和 ES 索引同步链路在 Kafka 关闭的本地同步模式下可用。

额外发现：第一次使用 `userId=10000` 运行时，HTTP 状态为 200，但业务返回 `code=500`，错误为用户不存在。说明本地压测用户准备和应用实际连接的数据源存在不一致，后续应统一压测数据库和应用数据库。

### 面试口径

```text
发布链路压测重点不是单纯追求接口 QPS，而是验证 MySQL 事务、Outbox 事件表、Kafka 异步同步和 ES 最终一致性是否稳定。压测后会检查 Outbox 状态和 ES 可查性，确认没有出现发布成功但索引长期缺失的问题。
```

## 5. 场景三：Token 秒杀压测

### 覆盖接口与链路

- `GET /api/token-events/current`
- `POST /api/token-events/{id}/claim`
- Redis Lua 原子扣库存
- Redis Set 防重复领取
- Kafka 异步订单
- MySQL 唯一索引兜底

### 运行命令

```bash
BASE_URL=http://127.0.0.1:8080/api \
USER_BASE_ID=10000 \
k6 run perf/k6/token-seckill.js
```

指定活动 ID：

```bash
BASE_URL=http://127.0.0.1:8080/api \
TOKEN_EVENT_ID=1 \
USER_BASE_ID=10000 \
k6 run perf/k6/token-seckill.js
```

### 结果记录

| 指标 | 结果 |
| --- | --- |
| 峰值并发 | 200 VU |
| 总请求数 | 77111 |
| 成功订单数 | 未通过，MySQL `token_order` 未产生订单 |
| 库存不足数 | 未统计 |
| 平均耗时 | 654.24 微秒 |
| p95 | 865.74 微秒 |
| p99 | 1.16 ms |
| 失败率 | HTTP 失败率 0.00%，但业务结果未通过 |
| 是否超卖 | 未发生 MySQL 订单，不能判定为通过 |
| 是否重复领取 | 未发生 MySQL 订单，不能判定为通过 |

### 验证 SQL

```sql
SELECT id, total_stock, remaining_stock FROM token_event ORDER BY id DESC LIMIT 3;

SELECT event_id, COUNT(*) AS order_count
FROM token_order
WHERE deleted = 0
GROUP BY event_id;

SELECT event_id, user_id, COUNT(*) AS c
FROM token_order
WHERE deleted = 0
GROUP BY event_id, user_id
HAVING c > 1;
```

### Redis 验证

```bash
redis-cli GET token:event:stock:1
redis-cli SCARD token:event:users:1
```

### 结果分析

本场景 HTTP 层通过，但业务层未通过，不能作为“秒杀成功压测”结果使用。

现象：

- k6 显示 `http_req_failed = 0.00%`，接口没有返回原始 5xx 页面。
- 手工请求 `POST /api/token-events/1/claim` 携带 `userId=10000` 返回 `用户不存在或未登录`。
- MySQL 中 `token_order` 数量为 0。
- Redis 中出现 `token:event:stock:1 = 99`，但 `token:event:users:1` 集合不存在或为空。

初步判断：

1. 压测用户种子写入的数据库与 Spring Boot 实际读取的数据库不一致，导致应用判定 `userId=10000` 不存在。
2. 秒杀压测脚本只检查了 HTTP 是否被处理，没有严格检查业务 `code=200` 和订单状态，因此误把业务失败也统计为 check 成功。
3. Redis 库存残留说明压测前后清理和业务结果校验需要加强。

后续修复：

- 统一应用数据源和压测数据源。
- 修改 `token-seckill.js`，区分 `code=200`、重复领取、库存不足和用户不存在。
- 增加 requestId 或 userId 维度的订单轮询校验。
- 压测前清理 Redis stock/users key，压测后比对 Redis 和 MySQL。

### 面试口径

```text
秒杀压测重点验证不超卖和不重复领取。主链路使用 Redis Lua，把判断库存、扣库存、记录领取用户放在 Redis 内原子执行；Kafka 负责异步削峰落单，MySQL 通过唯一索引兜底，消费端再通过 processed_event 表避免重复消费。
```

## 6. 场景四：文件上传压测

### 覆盖接口与链路

- `POST /api/files/upload`
- SHA-256 计算
- MinIO `putObject`
- MySQL `file_info` 写入
- 异步缩略图任务

### 运行命令

```bash
BASE_URL=http://127.0.0.1:8080/api \
RATE=5 \
DURATION=1m \
k6 run perf/k6/file-upload.js
```

### 结果记录

| 指标 | 结果 |
| --- | --- |
| 到达率 | 5 req/s |
| 总上传数 | 300 次请求 |
| 平均耗时 | 4.42 ms |
| p95 | 4.90 ms |
| p99 | 5.58 ms |
| 失败率 | HTTP 失败率 0.00%，但业务检查 0/300 成功 |
| MinIO 写入是否正常 | 未通过，接口业务返回 `上传文件失败` |

### 验证 SQL

```sql
SELECT COUNT(*) FROM file_info WHERE original_name LIKE 'perf-%';

SELECT sha256, COUNT(*) AS c
FROM file_info
GROUP BY sha256
HAVING c > 1;
```

### 结果分析

本场景未通过，不能作为文件上传成功压测结果使用。

现象：

- k6 HTTP 层 300 次请求全部得到响应，`http_req_failed = 0.00%`。
- 业务检查全部失败。
- 手工上传小文件返回：

```json
{"code":500,"message":"上传文件失败","data":null}
```

- 当前数据库 `file_info` 表结构缺少 `sha256`、`thumbnail_url`、`upload_status` 等新代码依赖字段，存在历史 schema 漂移。

结论：

文件上传链路当前受本地数据库表结构影响未通过。需要先执行完整 schema 迁移或重建本地库，再重新压测 MinIO 上传链路。

### 面试口径

```text
文件上传压测主要观察 MinIO I/O 和数据库元信息写入能力。上传前先计算 SHA-256，命中已有文件则直接秒传，未命中才写 MinIO 和 file_info，避免重复文件占用对象存储空间。
```

## 7. 场景五：可运行作品预览压测

### 覆盖接口

- `GET /api/works/{id}/preview`

### 运行命令

LeStok：

```bash
BASE_URL=http://127.0.0.1:8080/api \
HOT_WORK_ID=10101 \
VUS=30 \
DURATION=1m \
k6 run perf/k6/project-preview.js
```

Groundnet：

```bash
HOT_WORK_ID=10102 k6 run perf/k6/project-preview.js
```

Raft：

```bash
HOT_WORK_ID=10103 k6 run perf/k6/project-preview.js
```

### 结果记录

| 项目 | 并发 | 平均耗时 | p95 | p99 | 失败率 | 运行状态 |
| --- | --- | --- | --- | --- | --- | --- |
| LeStok | 30 VU | 2.38 ms | 3.37 ms | 4.16 ms | 0.00% | RUNNING |
| Groundnet | 30 VU | 本轮未测 | 本轮未测 | 本轮未测 | 本轮未测 | 启动时已预热 |
| Raft | 30 VU | 本轮未测 | 本轮未测 | 本轮未测 | 本轮未测 | 启动时已预热 |

### 结果分析

本场景通过。本轮压测 LeStok 项目预览：

- `GET /api/works/10101/preview`
- 7104 次请求
- RPS 117.54
- p95 3.37 ms
- p99 4.16 ms
- 失败率 0.00%

同时 `GET /api/projects/10101/runtime/status` 返回 `RUNNING`，说明预热后的可信种子项目可稳定返回真实运行 URL。

### 面试口径

```text
可运行作品预览接口本身比较轻，主要查询 work_project 并返回运行 URL。真正耗时的是项目实例冷启动，所以我把可信种子项目设计成 Spring Boot 启动后预热，用户点击时直接返回已运行实例的 URL，避免首屏等待。
```

## 8. 汇总结果表

| 场景 | 压测规模 | 平均耗时 | p95 | p99 | RPS | 失败率 | 结论 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 作品混合读 | 120 VU | 18.53 ms | 75.09 ms | 156.98 ms | 191.27 | 0.00% | 通过 |
| 作品发布 | 10 req/s | 18.16 ms | 16.94 ms | 165.60 ms | 10.00 | 0.00% | 通过，Kafka 关闭本地同步模式 |
| Token 秒杀 | 200 VU | 654.24 微秒 | 865.74 微秒 | 1.16 ms | 1283.22 | HTTP 0.00% | 未通过业务校验，压测用户/数据源存在问题 |
| 文件上传 | 5 req/s | 4.42 ms | 4.90 ms | 5.58 ms | 5.00 | HTTP 0.00% | 未通过业务校验，`file_info` schema 漂移 |
| 项目预览 | 30 VU | 2.38 ms | 3.37 ms | 4.16 ms | 117.54 | 0.00% | 通过 |

## 9. 当前可预期瓶颈

根据本轮实测和暴露问题，当前瓶颈和风险如下：

1. 读链路目前表现稳定，后续更大数据量下瓶颈预计在 Elasticsearch 查询和索引刷新。
2. 发布链路在 10 req/s 下稳定，但本轮未启用 Kafka，需要补 Kafka 开启后的 Outbox 积压和消费延迟压测。
3. Token 秒杀脚本和压测数据准备需要修正，当前不能证明不超卖。
4. 文件上传当前被 schema 漂移阻断，需要先补齐表结构迁移。
5. 项目预览接口本身较轻，真正风险在项目运行实例冷启动、端口管理和沙箱资源隔离。

## 10. 后续优化方向

- 作品详情缓存增加热点预热和缓存空值，减少缓存穿透。
- Outbox 增加定时补偿任务和失败事件重放接口，并补 Kafka 开启模式压测。
- 修复 Token 秒杀压测脚本：必须校验业务 `code`、订单状态、Redis/MySQL 一致性。
- 统一压测数据源，避免 Docker MySQL 与应用实际 MySQL 不一致。
- 补齐数据库迁移方案，解决 `file_info` 历史表结构缺字段问题。
- 文件上传改为 MinIO 原生 multipart，减少本地磁盘合并压力。
- 项目运行层改为 Docker 沙箱 + 反向代理 + 资源配额。
- k6 压测结果接入 Prometheus / Grafana，统一观察 JVM、HTTP、Redis、MySQL、Kafka 指标。

## 11. 简历可补充表达

基于本轮真实数据，可以谨慎补充为：

```text
使用 k6 对作品读链路、发布链路和项目预览链路进行压测，120 VU 混合读场景 p95 75ms、失败率 0，作品发布 10 req/s 场景 p95 17ms、失败率 0，项目预览 30 VU 场景 p95 3.37ms。
```

不要在简历里写成：

```text
完成 Token 秒杀和文件上传压测并全部通过。
```

原因是本轮 Token 秒杀和文件上传都暴露了业务校验问题，需要修复后重测。
