package com.example.mcpgateway.service.imply;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectApiConfigService {

    private final ArkLlmClient arkLlmClient;

    public void writeProjectApiConfig(Path appRoot) {
        Map<String, String> env = arkLlmClient.env();
        if (env.isEmpty() || appRoot == null) {
            return;
        }
        writeEnvFile(appRoot.resolve(".env.local"), env);
        writeEnvFile(appRoot.resolve(".env"), env);
        if (Files.isDirectory(appRoot.resolve("backend"))) {
            writeEnvFile(appRoot.resolve("backend/.env"), env);
        }
    }

    public void ensureLeStokConfig(Path seedRoot) {
        Map<String, String> env = arkLlmClient.env();
        if (env.isEmpty() || seedRoot == null) {
            return;
        }
        Path lestok = seedRoot.resolve("LeStok").normalize();
        writeEnvFile(lestok.resolve(".env.local"), env);
        writeEnvFile(lestok.resolve(".env"), env);
        writeEnvFile(lestok.resolve("backend/.env"), env);
    }

    private void writeEnvFile(Path path, Map<String, String> env) {
        try {
            Files.createDirectories(path.getParent());
            Map<String, String> merged = new LinkedHashMap<>(readEnvFile(path));
            merged.putAll(env);
            StringBuilder builder = new StringBuilder();
            merged.forEach((key, value) -> builder.append(key).append("=").append(value).append('\n'));
            Files.writeString(path, builder.toString());
        } catch (IOException e) {
            log.warn("写入项目 API 配置失败: {}", path, e);
        }
    }

    private Map<String, String> readEnvFile(Path path) throws IOException {
        if (!Files.exists(path)) {
            return Map.of();
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : Files.readAllLines(path)) {
            String trimmed = line.trim();
            if (trimmed.isBlank() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                continue;
            }
            int index = trimmed.indexOf('=');
            String key = trimmed.substring(0, index).trim();
            String value = trimmed.substring(index + 1).trim();
            if (!key.isBlank()) {
                values.put(key, value);
            }
        }
        return values;
    }
}
