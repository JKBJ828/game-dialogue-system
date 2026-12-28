package com.dialogue.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 自动初始化外部 JSON 数据源联动扩展表（兼容 H2 测试库与最小权限 MySQL 账号）。
 * 若表已存在则跳过 DDL，不触发 CREATE 权限报错。
 */
@Component
@RequiredArgsConstructor
public class ExternalSchemaInitializer {

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void initTables() {
        if (!tableExists("ext_data_source")) {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS ext_data_source (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        project_id BIGINT NOT NULL,
                        category_name VARCHAR(120) NOT NULL,
                        file_path VARCHAR(500) NOT NULL,
                        preset_type VARCHAR(40) NOT NULL DEFAULT 'generic',
                        field_mapping_json TEXT,
                        auto_writeback TINYINT NOT NULL DEFAULT 1,
                        backup_created TINYINT NOT NULL DEFAULT 0,
                        last_sync_at DATETIME NULL,
                        created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                        updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
        }
        if (!tableExists("ext_chapter_binding")) {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS ext_chapter_binding (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        chapter_id BIGINT NOT NULL,
                        source_id BIGINT NOT NULL,
                        item_key VARCHAR(120) NOT NULL,
                        custom_headers_json TEXT,
                        script_index_json MEDIUMTEXT,
                        last_writeback_status VARCHAR(40) DEFAULT 'SYNCED',
                        last_writeback_message VARCHAR(500) DEFAULT '',
                        last_writeback_at DATETIME NULL,
                        CONSTRAINT uk_ext_binding_chapter UNIQUE (chapter_id)
                    )
                    """);
        }
    }

    private boolean tableExists(String tableName) {
        try {
            jdbcTemplate.queryForList("SELECT 1 FROM " + tableName + " LIMIT 1");
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }
}
