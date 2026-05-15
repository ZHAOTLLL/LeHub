FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates \
        curl \
        python3 \
        python3-pip \
        libprotobuf23 \
        libboost-serialization1.74.0 \
        libstdc++6 \
    && rm -rf /var/lib/apt/lists/*

COPY --from=build /workspace/target/*.jar /app/app.jar
COPY src/main/resources/vibecoding-seed-works /app/seed-works

RUN printf '%s\n' \
        'ARK_API_KEY=' \
        'ARK_MODEL_ID=doubao-seed-2-0-pro-260215' \
        'ARK_DEFAULT_MODEL=doubao-seed-2-0-pro-260215' \
        'LIAR_SUMMARY_MODEL=doubao-seed-2-0-pro-260215' \
        'LIAR_BOT_LLM=0' \
        > /app/seed-works/MyGame-main/.env.local \
    && touch /app/seed-works/MyGameKvDev/.env.local \
    && touch /app/seed-works/LeStok/backend/.env

RUN if [ -f /app/seed-works/LeStok/backend/requirements.txt ]; then \
        python3 -m pip install --no-cache-dir -r /app/seed-works/LeStok/backend/requirements.txt; \
    fi \
    && chmod +x /app/seed-works/MyGame-main/build/groundnet 2>/dev/null || true \
    && chmod +x /app/seed-works/MyGameKvDev/bin/raftCoreRun 2>/dev/null || true \
    && chmod +x /app/seed-works/MyGameKvDev/bin/archive_http_bridge 2>/dev/null || true \
    && mkdir -p /app/data/vibecoding-projects /app/data/project-runtime-logs /app/data/file-upload-chunks

ENV APP_SEED_PROJECTS_SOURCE_PATH=/app/seed-works \
    APP_PROJECTS_STORAGE_PATH=/app/data/vibecoding-projects \
    APP_PROJECT_RUNTIME_LOG_PATH=/app/data/project-runtime-logs \
    APP_PROJECT_RUNTIME_BIND_HOST=0.0.0.0 \
    APP_PROJECT_RUNTIME_PUBLIC_HOST=localhost

EXPOSE 8080 18001 18011 8765 18003

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
