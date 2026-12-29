-- 游戏道具图鉴库扩展表（RPG Maker 风格道具定名 + 双层说明 + 外部 JSON/CSV 无损双向同步）
USE game_dialogue_db;

CREATE TABLE IF NOT EXISTS game_item (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL COMMENT '所属项目ID',
    item_code VARCHAR(100) NOT NULL COMMENT '道具唯一编码(程序引用ID，如 traveler_sword)',
    name VARCHAR(120) NOT NULL COMMENT '道具标准定名',
    aliases VARCHAR(255) DEFAULT '' COMMENT '曾用名/禁用别称(逗号分隔，联动台词一致性检查)',
    category VARCHAR(40) NOT NULL DEFAULT 'consumable' COMMENT 'RPG Maker 大类: consumable/equipment/key_item/collectible/stamp',
    sub_category VARCHAR(60) DEFAULT '' COMMENT '子槽位或细类: 武器/防具/饰品/披挂/小物/回忆/印章等',
    description TEXT NULL COMMENT '功能或外观说明(RPG Maker 顶部说明栏)',
    flavor_text TEXT NULL COMMENT '世界观风味寄语/剧情说明(flavor_text)',
    shop_flavor_text TEXT NULL COMMENT '商店货架专属陈列寄语(如 travel_shop.json)',
    note_tags TEXT NULL COMMENT '策划备注与标签(仿 RPG Maker <Note> 栏，不污染运行表)',
    price_gold INT NULL COMMENT '参考价格/出售金币',
    stats_summary VARCHAR(500) DEFAULT '' COMMENT '只读游戏数值摘要(属性/套装/合成/掉落率)',
    icon_path VARCHAR(500) DEFAULT '' COMMENT '自动映射的外部本机图标路径',
    illustration_path VARCHAR(500) DEFAULT '' COMMENT '自动映射的外部本机详情插画路径',
    icon_version CHAR(36) NULL COMMENT '编辑器自定义上传图标版本',
    icon_image MEDIUMBLOB NULL COMMENT '编辑器自定义上传图标 PNG/JPEG/WEBP',
    source_file VARCHAR(500) DEFAULT '' COMMENT '绑定的外部道具 JSON/CSV 文件路径',
    shop_source_file VARCHAR(500) DEFAULT '' COMMENT '关联的外部商店 JSON 文件路径',
    source_meta_json TEXT NULL COMMENT '外部文件原位无损写回定位元数据',
    auto_writeback TINYINT NOT NULL DEFAULT 1 COMMENT '修改后是否自动无损写回原文件',
    last_sync_status VARCHAR(40) DEFAULT 'LOCAL' COMMENT 'LOCAL/IMPORTED/SYNCED/ERROR',
    last_sync_message VARCHAR(500) DEFAULT '' COMMENT '最近一次同步说明',
    sort_order INT NOT NULL DEFAULT 2147483647 COMMENT '显示排序序号',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_project_item_code (project_id, item_code),
    KEY idx_item_project_sort (project_id, sort_order, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏道具图鉴库表';
