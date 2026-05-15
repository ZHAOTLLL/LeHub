# LeHub / Vibe Coding Content Platform

LeHub is a Spring Boot based Vibe Coding content platform. It supports work publishing, search, comments, likes, favorites, token seckill, file upload, project ZIP upload, and online preview for trusted seed projects.

## What Is Included

- Spring Boot backend source code.
- Static frontend files served by Spring Boot.
- MySQL schema and seed initialization logic.
- Dockerfile and Docker Compose configuration.
- AI-facing module documents under `docs/aidocs`.
- k6 performance test scripts under `perf/k6`.
- Source code for demo seed projects under `src/main/resources/vibecoding-seed-works`.

Generated files are intentionally excluded, including:

- Maven `target/`
- local runtime `data/`
- virtual environments
- `node_modules`
- frontend `dist`
- C++ `build`, `bin`, `lib`
- local `.env` files
- local database/log/cache files

## Quick Start With Docker

Only Docker is required on a new machine.

```bash
docker compose up -d --build
```

Open:

```text
http://localhost:8080/api/
```

More details:

- `docs/docker-run.md`
- `docs/backend-api-list.md`
- `docs/aidocs/README.md`

## Local Development

Java 21 is recommended.

```bash
./mvnw spring-boot:run
```

The platform expects MySQL, Redis, Elasticsearch, Kafka, and MinIO. Docker Compose is the easiest way to start them together.

## Demo Seed Projects

The repository keeps seed project source code for demonstration and learning:

- `LeStok`: FastAPI + agent workflow + frontend.
- `MyGame-main`: C++/Lua/Web game project.
- `MyGameKvDev`: C++ Raft battlefield ledger project.

Compiled binaries and local dependency folders are not committed. In production, untrusted uploaded projects should run in an isolated Docker/Runner sandbox instead of the main Spring Boot process.
