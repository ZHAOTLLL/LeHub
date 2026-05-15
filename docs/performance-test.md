# Vibe Coding 压测方案

本文档用于补齐项目压测材料。当前压测工具选择 k6，重点覆盖简历中提到的几条核心链路：

- 作品发布与检索
- MySQL + Outbox + Kafka/ES 同步链路
- Token 秒杀 Redis Lua 链路
- 文件上传 / MinIO 链路
- 可运行作品预览入口

## 1. 环境准备

本地启动依赖：

```bash
docker compose up -d
mvn spring-boot:run -DskipTests
```

如果要压 Token 秒杀并发，建议先准备压测用户：

```bash
mysql -uroot -proot123456 vibe_coding < perf/seed-load-users.sql
```

安装 k6：

```bash
sudo gpg -k || true
curl -s https://dl.k6.io/key.gpg | sudo gpg --dearmor -o /usr/share/keyrings/k6-archive-keyring.gpg
echo "deb [signed-by=/usr/share/keyrings/k6-archive-keyring.gpg] https://dl.k6.io/deb stable main" | sudo tee /etc/apt/sources.list.d/k6.list
sudo apt update
sudo apt install -y k6
```

也可以用 Docker 运行 k6。

## 2. 通用变量

默认服务地址：

```bash
export BASE_URL=http://127.0.0.1:8080/api
```

常用变量：

```bash
export TEST_USER_ID=1
export HOT_WORK_ID=10101
export SEARCH_KEYWORD=Redis
```

## 3. 作品读链路压测

覆盖：

- `GET /api/works`
- `GET /api/works?keyword=...`
- `GET /api/works/{id}`
- `GET /api/works/hot`

运行：

```bash
k6 run perf/k6/work-read.js
```

关注指标：

- `http_reqs`
- `http_req_duration p95/p99`
- `http_req_failed`
- Redis 命中后详情接口耗时是否下降
- ES 查询是否成为瓶颈

建议简历/面试表述：

```text
使用 k6 对作品列表、搜索、详情和热榜进行混合读压测，通过 Redis 缓存详情页、ES 承担搜索查询、Redis ZSet 承担热榜排序，降低 MySQL 直接查询压力。
```

## 4. 作品发布链路压测

覆盖：

- `POST /api/works`
- MySQL 写入
- Outbox 写入
- ES 同步
- Redis 热榜同步

运行：

```bash
RATE=10 DURATION=1m TEST_USER_ID=1 k6 run perf/k6/work-publish.js
```

Kafka 开启时：

```bash
APP_KAFKA_ENABLED=true mvn spring-boot:run -DskipTests
RATE=20 DURATION=2m TEST_USER_ID=1 k6 run perf/k6/work-publish.js
```

关注指标：

- 发布接口 p95/p99
- `outbox_event` 中 `NEW/FAILED/SENT` 数量
- `processed_event` 是否出现重复消费保护记录
- ES 中作品是否最终可查

验证 SQL：

```sql
SELECT status, COUNT(*) FROM outbox_event GROUP BY status;
SELECT COUNT(*) FROM work WHERE title LIKE '压测作品%';
```

## 5. Token 秒杀压测

覆盖：

- `GET /api/token-events/current`
- `POST /api/token-events/{id}/claim`
- Redis Lua 原子扣库存
- Kafka 异步订单或本地降级订单
- 防重复领取

运行：

```bash
USER_BASE_ID=10000 k6 run perf/k6/token-seckill.js
```

如果指定活动：

```bash
TOKEN_EVENT_ID=1 USER_BASE_ID=10000 k6 run perf/k6/token-seckill.js
```

关注指标：

- 是否超卖
- 同一用户是否重复领取
- Redis 库存和 MySQL 订单是否一致
- Kafka 开启时 PROCESSING 订单是否最终变为 SUCCESS

验证 SQL：

```sql
SELECT event_id, COUNT(*) FROM token_order WHERE deleted = 0 GROUP BY event_id;
SELECT event_id, user_id, COUNT(*) c FROM token_order WHERE deleted = 0 GROUP BY event_id, user_id HAVING c > 1;
SELECT * FROM token_event ORDER BY id DESC LIMIT 3;
```

面试回答重点：

```text
秒杀接口没有直接打 MySQL 扣库存，而是先用 Redis Lua 原子完成库存判断、扣减和用户领取标记，再通过 Kafka 异步落单，MySQL 唯一键和消费幂等表兜底防重复。
```

## 6. 文件上传压测

覆盖：

- `POST /api/files/upload`
- SHA-256 计算
- MinIO putObject
- `file_info` 写入

运行：

```bash
RATE=5 DURATION=1m k6 run perf/k6/file-upload.js
```

关注指标：

- 上传接口 p95/p99
- MinIO 吞吐
- MySQL `file_info` 增长
- 相同 sha256 文件是否秒传

验证 SQL：

```sql
SELECT COUNT(*) FROM file_info WHERE original_name LIKE 'perf-%';
SELECT sha256, COUNT(*) c FROM file_info GROUP BY sha256 HAVING c > 1;
```

## 7. 项目预览压测

覆盖：

- `GET /api/works/{id}/preview`
- `work_project` 查询
- `ProjectRuntimeService` 状态检查

运行：

```bash
HOT_WORK_ID=10101 VUS=30 DURATION=1m k6 run perf/k6/project-preview.js
```

也可以压另外两个种子项目：

```bash
HOT_WORK_ID=10102 k6 run perf/k6/project-preview.js
HOT_WORK_ID=10103 k6 run perf/k6/project-preview.js
```

关注指标：

- preview 接口延迟
- 种子服务端口是否健康
- iframe 页面是否可打开

## 8. 本轮结果入口

本轮 k6 实测结果已经整理到 [performance-result.md](performance-result.md)，原始输出保存在 `perf/results/`。

| 场景 | 当前结论 | 说明 |
| --- | --- | --- |
| 作品混合读 | 通过 | 120 VU，p95 75.09 ms，失败率 0 |
| 作品发布 | 通过 | 10 req/s，使用有效用户 `userId=6`，业务检查 601/601 成功 |
| Token 秒杀 | 未通过业务校验 | HTTP 层稳定，但压测用户/数据源不一致，未产生有效订单 |
| 文件上传 | 未通过业务校验 | HTTP 层稳定，但本地 `file_info` 表结构缺字段，接口返回上传失败 |
| 项目预览 | 通过 | 30 VU，p95 3.37 ms，失败率 0 |

注意：Token 秒杀和文件上传不能写成“压测通过”，需要修复数据源和 schema 漂移后重新跑。

## 9. 面试回答口径

可以这样说：

```text
项目后续我补了 k6 压测脚本，按核心链路拆成读多场景、发布写场景、Token 秒杀、文件上传和项目预览。读链路主要验证 Redis 缓存、ES 搜索和 Redis ZSet 热榜的查询延迟；写链路主要观察 MySQL 事务、Outbox、Kafka 和 ES 最终一致同步；秒杀链路重点验证 Redis Lua 不超卖、Kafka 异步订单和唯一键防重复。
```

如果被问压测发现了什么，可以按真实结果补：

```text
读链路和作品发布链路在本地压测下是通过的；Token 秒杀和文件上传暴露了测试环境问题，前者是压测用户和应用数据源不一致，后者是历史 file_info 表没有同步到最新 schema。这说明压测不只是看 HTTP 失败率，还要校验业务返回码、订单落库、库存一致性和文件元信息写入。
```
