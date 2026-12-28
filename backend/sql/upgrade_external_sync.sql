-- 外部 JSON 数据源联动扩展表（幂等增量升级脚本，不影响原有表与数据）
USE game_dialogue_db;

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
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    KEY idx_ext_source_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='外部游戏 JSON 数据源分类配置';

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
    CONSTRAINT uk_ext_binding_chapter UNIQUE (chapter_id),
    KEY idx_ext_binding_source (source_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='章节与外部 JSON 条目绑定及表头配置';

-- 已安装外部同步的数据库，记录脚本步骤及选项在原文件中的位置。
SET @upgrade_script_index = IF(EXISTS(
    SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='ext_chapter_binding' AND column_name='script_index_json'
), 'SELECT 1', 'ALTER TABLE ext_chapter_binding ADD COLUMN script_index_json MEDIUMTEXT NULL');
PREPARE stmt FROM @upgrade_script_index;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
