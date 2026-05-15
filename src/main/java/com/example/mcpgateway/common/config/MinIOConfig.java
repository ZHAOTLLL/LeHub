package com.example.mcpgateway.common.config;
import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MinIOConfig {
    @Bean
    public MinioClient minIOClient(@Value("${app.minio.endpoint:http://localhost:9000}") String endpoint,
                                   @Value("${app.minio.access-key:minioadmin}") String accessKey,
                                   @Value("${app.minio.secret-key:minioadmin123}") String secretKey) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }

}
