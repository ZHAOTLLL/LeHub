package com.example.mcpgateway.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Order(1)
@Component
@RequiredArgsConstructor
public class SchemaMigrationRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        ensureTokenOrderRequestId();
        ensureFileInfoUploadColumns();
    }

    private void ensureTokenOrderRequestId() {
        if (!tableExists("token_order")) {
            return;
        }
        if (!columnExists("token_order", "request_id")) {
            jdbcTemplate.execute("ALTER TABLE token_order ADD COLUMN request_id VARCHAR(128) NULL AFTER order_no");
            log.info("数据库迁移完成: token_order.request_id");
        }
        if (!indexExists("token_order", "uk_token_request") && !hasDuplicateNonNullValue("token_order", "request_id")) {
            jdbcTemplate.execute("ALTER TABLE token_order ADD UNIQUE KEY uk_token_request (request_id)");
            log.info("数据库迁移完成: token_order.uk_token_request");
        }
    }

    private void ensureFileInfoUploadColumns() {
        if (!tableExists("file_info")) {
            return;
        }
        addColumnIfMissing("file_info", "sha256", "ALTER TABLE file_info ADD COLUMN sha256 VARCHAR(64) NULL AFTER content_type");
        addColumnIfMissing("file_info", "thumbnail_url", "ALTER TABLE file_info ADD COLUMN thumbnail_url VARCHAR(512) NULL AFTER sha256");
        addColumnIfMissing("file_info", "upload_status", "ALTER TABLE file_info ADD COLUMN upload_status VARCHAR(32) NOT NULL DEFAULT 'COMPLETED' AFTER thumbnail_url");
        if (!indexExists("file_info", "uk_file_sha256") && !hasDuplicateNonNullValue("file_info", "sha256")) {
            jdbcTemplate.execute("ALTER TABLE file_info ADD UNIQUE KEY uk_file_sha256 (sha256)");
            log.info("数据库迁移完成: file_info.uk_file_sha256");
        }
    }

    private void addColumnIfMissing(String tableName, String columnName, String sql) {
        if (!columnExists(tableName, columnName)) {
            jdbcTemplate.execute(sql);
            log.info("数据库迁移完成: {}.{}", tableName, columnName);
        }
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.tables
                WHERE table_schema = DATABASE()
                  AND table_name = ?
                """, Integer.class, tableName);
        return count != null && count > 0;
    }

    private boolean columnExists(String tableName, String columnName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_schema = DATABASE()
                  AND table_name = ?
                  AND column_name = ?
                """, Integer.class, tableName, columnName);
        return count != null && count > 0;
    }

    private boolean indexExists(String tableName, String indexName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.statistics
                WHERE table_schema = DATABASE()
                  AND table_name = ?
                  AND index_name = ?
                """, Integer.class, tableName, indexName);
        return count != null && count > 0;
    }

    private boolean hasDuplicateNonNullValue(String tableName, String columnName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM (
                  SELECT 1
                  FROM %s
                  WHERE %s IS NOT NULL AND %s <> ''
                  GROUP BY %s
                  HAVING COUNT(*) > 1
                  LIMIT 1
                ) t
                """.formatted(tableName, columnName, columnName, columnName), Integer.class);
        boolean duplicated = count != null && count > 0;
        if (duplicated) {
            log.warn("数据库迁移跳过唯一索引，存在重复值: {}.{}", tableName, columnName);
        }
        return duplicated;
    }
}
