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
        if (!tableExists("game_item")) {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS game_item (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        project_id BIGINT NOT NULL,
                        item_code VARCHAR(100) NOT NULL,
                        name VARCHAR(120) NOT NULL,
                        aliases VARCHAR(255) DEFAULT '',
                        category VARCHAR(40) NOT NULL DEFAULT 'consumable',
                        sub_category VARCHAR(60) DEFAULT '',
                        description TEXT NULL,
                        flavor_text TEXT NULL,
                        shop_flavor_text TEXT NULL,
                        note_tags TEXT NULL,
                        price_gold INT NULL,
                        stats_summary VARCHAR(500) DEFAULT '',
                        icon_path VARCHAR(500) DEFAULT '',
                        illustration_path VARCHAR(500) DEFAULT '',
                        icon_version CHAR(36) NULL,
                        icon_image MEDIUMBLOB NULL,
                        source_file VARCHAR(500) DEFAULT '',
                        shop_source_file VARCHAR(500) DEFAULT '',
                        source_meta_json TEXT NULL,
                        auto_writeback TINYINT NOT NULL DEFAULT 1,
                        last_sync_status VARCHAR(40) DEFAULT 'LOCAL',
                        last_sync_message VARCHAR(500) DEFAULT '',
                        sort_order INT NOT NULL DEFAULT 2147483647,
                        created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                        updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT uk_project_item_code UNIQUE (project_id, item_code)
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
