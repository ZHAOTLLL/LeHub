# Docker 一键运行说明

更新时间：2026-05-15

## 目标

换一台电脑后，只需要安装 Docker Desktop 或 Docker Engine + Docker Compose，就可以启动整套 Vibe Coding 内容平台。

不需要在新电脑上安装：

- JDK
- Maven
- Spring Boot
- MySQL
- Redis
- Elasticsearch
- Kafka
- MinIO
- Python 依赖

## 启动方式

在项目根目录执行：

```bash
docker compose up --build
```

后台启动：

```bash
docker compose up -d --build
```

访问入口：

- 平台首页：http://localhost:8080/api/
- Actuator 健康检查：http://localhost:8080/api/actuator/health
- MinIO 控制台：http://localhost:9001
- LeStok 前端：http://localhost:18011/
- Groundnet：http://localhost:8765/
- Raft 档案账本：http://localhost:18003/

默认账号：

- 管理员：`admin / 123456`
- 普通用户：`lin / 123456`、`mia / 123456`、`chen / 123456`、`ava / 123456`、`noah / 123456`

## Compose 包含的服务

| 服务 | 镜像/来源 | 端口 | 作用 |
| --- | --- | --- | --- |
| `app` | 本项目 `Dockerfile` 构建 | `8080` | Spring Boot 平台服务 |
| `mysql` | `mysql:8.0` | `3306` | 业务主库 |
| `redis` | `redis:7.2` | `6379` | 缓存、热榜、秒杀库存 |
| `elasticsearch` | `elasticsearch:8.13.0` | `9200` | 作品检索索引 |
| `kafka` | `confluentinc/cp-kafka:7.5.0` | `9092` | 异步事件 |
| `minio` | `minio/minio` | `9000` / `9001` | 对象存储和控制台 |

## Docker 模式做了什么

`Dockerfile` 使用多阶段构建：

1. Maven 镜像编译 Spring Boot 项目。
2. JRE 镜像运行最终 jar。
3. 安装 Python、pip、C++ 运行库。
4. 拷贝可信种子项目运行产物。
5. 安装 LeStok FastAPI 所需 Python 依赖。
6. 暴露平台端口和三个种子项目体验端口。

应用通过环境变量连接容器内中间件：

```yaml
SPRING_DATASOURCE_URL: jdbc:mysql://mysql:3306/vibe_coding...
SPRING_DATA_REDIS_HOST: redis
SPRING_KAFKA_BOOTSTRAP_SERVERS: kafka:29092
SPRING_ELASTICSEARCH_URIS: http://elasticsearch:9200
APP_MINIO_ENDPOINT: http://minio:9000
```

## 数据持久化

Compose 使用 Docker volume 保存数据：

- `mysql-data`
- `redis-data`
- `es-data`
- `kafka-data`
- `minio-data`
- `app-data`

停止容器但保留数据：

```bash
docker compose down
```

停止并清空所有数据：

```bash
docker compose down -v
```

## 种子项目说明

当前 Docker 镜像会把三个可信种子项目打进 `app` 容器：

- LeStok：FastAPI 后端 + 静态前端，端口 `18001` / `18011`
- Groundnet：C++ 游戏服务器，端口 `8765`
- Raft 档案账本：C++ Raft + HTTP bridge，端口 `18003`

Spring Boot 启动后会自动预热这三个种子项目。为了让浏览器从宿主机访问，Docker 模式下运行进程绑定 `0.0.0.0`，返回给前端的体验地址使用 `localhost`。

## 注意事项

1. 首次构建会比较慢，因为需要下载 Maven 依赖、Python 依赖和中间件镜像。
2. Elasticsearch 和 Kafka 比较吃内存，建议 Docker 可用内存至少 6GB。
3. `src/main/resources/vibecoding-seed-works/**/.env*` 不会被打进镜像，Dockerfile 会写入演示用空环境变量，避免本地密钥泄露。
4. 用户上传的项目当前保存在 `app-data` volume 里。
5. 当前是演示版容器化：可信种子项目运行在 `app` 容器内。生产版本应把用户上传项目放到独立 Runner / Docker 沙箱里运行。
6. 如果本机磁盘空间太低，Elasticsearch 可能进入只读保护，搜索索引写入会失败；演示环境已配置关闭磁盘水位限制，但仍建议保留足够磁盘空间。

## 常用命令

查看日志：

```bash
docker compose logs -f app
```

重新构建应用：

```bash
docker compose build app
docker compose up -d app
```

进入应用容器：

```bash
docker compose exec app bash
```

检查 MySQL：

```bash
docker compose exec mysql mysql -uroot -proot123456 vibe_coding
```
