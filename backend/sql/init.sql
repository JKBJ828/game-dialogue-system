-- ============================================================================
-- 基于SpringBoot的游戏剧情对话管理系统 数据库初始化脚本
-- 数据库: MySQL 8.0+
-- 字符集: utf8mb4
-- ============================================================================

CREATE DATABASE IF NOT EXISTS `game_dialogue_db`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE `game_dialogue_db`;

-- 1. 游戏项目表
DROP TABLE IF EXISTS character_network;
DROP TABLE IF EXISTS `sys_project`;
CREATE TABLE `sys_project` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '项目ID',
    `name` VARCHAR(100) NOT NULL COMMENT '项目名称',
    `code` VARCHAR(50) NOT NULL COMMENT '项目代号(唯一标识)',
    `description` TEXT COMMENT '项目简介与世界观说明',
    `genre` VARCHAR(50) DEFAULT 'RPG' COMMENT '游戏类型(RPG/AVG/SLG/ACT等)',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1-进行中, 2-已归档)',
    `created_by` VARCHAR(50) DEFAULT '主策划' COMMENT '创建人',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_project_code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏项目表';

CREATE TABLE IF NOT EXISTS character_network (
    project_id BIGINT NOT NULL PRIMARY KEY,
    graph_json MEDIUMTEXT NOT NULL COMMENT '角色位置、无向连线及修订号',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_network_project FOREIGN KEY (project_id) REFERENCES sys_project(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目角色关系网';

-- 2. 剧情章节表
DROP TABLE IF EXISTS `dialogue_chapter`;
CREATE TABLE `dialogue_chapter` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '章节ID',
    `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
    `chapter_code` VARCHAR(50) NOT NULL COMMENT '章节编号(如CH01)',
    `title` VARCHAR(150) NOT NULL COMMENT '章节标题',
    `summary` TEXT COMMENT '章节剧情梗概',
    `sort_order` INT DEFAULT 1 COMMENT '排序序号',
    `entry_node_id` BIGINT DEFAULT NULL COMMENT '起始入口节点ID',
    `version_no` INT DEFAULT 1 COMMENT '当前版本号',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_chapter_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='剧情章节表';

-- 3. 角色库表 (二期扩展功能)
DROP TABLE IF EXISTS `game_character`;
CREATE TABLE `game_character` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '角色ID',
    `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
    `char_code` VARCHAR(50) NOT NULL COMMENT '角色编码(程序调用ID)',
    `name` VARCHAR(80) NOT NULL COMMENT '角色名称',
    `role_type` VARCHAR(40) DEFAULT 'NPC' COMMENT '角色定位(主角/同伴/反派/NPC/旁白)',
    `avatar_color` VARCHAR(20) DEFAULT '#409EFF' COMMENT '节点标识色',
    `personality` VARCHAR(255) COMMENT '性格与口癖备注',
    `description` TEXT COMMENT '背景设定',
    sort_order INT NOT NULL DEFAULT 2147483647 COMMENT '角色卡显示顺序，未排序及新角色按ID追加',
    portrait TINYINT UNSIGNED NULL COMMENT '角色头像序号 0 至 8',
    keywords VARCHAR(255) NULL COMMENT '角色检索关键词',
    relationships TEXT NULL COMMENT '人物关系',
    sample_dialogue TEXT NULL COMMENT '示例台词',
    avatar_version CHAR(36) NULL COMMENT '自定义头像版本',
    sprite_version CHAR(36) NULL COMMENT '角色立绘版本',
    avatar_image MEDIUMBLOB NULL COMMENT '自定义头像 PNG 或 JPEG',
    sprite_image MEDIUMBLOB NULL COMMENT '角色立绘 PNG 或 JPEG',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_char_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏角色库表';

-- 4. 术语库表 (二期扩展功能)
DROP TABLE IF EXISTS `game_glossary`;
CREATE TABLE `game_glossary` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '术语ID',
    `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
    `term` VARCHAR(100) NOT NULL COMMENT '标准术语名称',
    `aliases` VARCHAR(255) DEFAULT '' COMMENT '常见别称/禁用误写(逗号分隔)',
    `category` VARCHAR(50) DEFAULT '世界观' COMMENT '分类(世界观/地点/道具/组织/技能)',
    `definition` TEXT COMMENT '术语释义',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_glossary_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏世界观术语库表';

-- 5. 对话节点表 (核心统一数据结构 - 顶点 V)
-- 统一结构说明:
--   每个节点包含: 节点编码、类型(START/DIALOGUE/BRANCH/END)、说话人、台词内容、默认跳转目标、画布坐标(pos_x, pos_y)
--   当节点为单链线性剧情时，通过一条默认连线指向下一节点；
--   当节点为分支选择时，通过多条带选项文本的连线(dialogue_edge)指向不同目标节点；
--   当多条分支汇合时，不同源节点的连线指向同一个目标节点即可。
DROP TABLE IF EXISTS `dialogue_node`;
CREATE TABLE `dialogue_node` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '节点ID',
    `chapter_id` BIGINT NOT NULL COMMENT '所属章节ID',
    `node_key` VARCHAR(64) NOT NULL COMMENT '节点业务标识(如N001，导出供程序引用)',
    `node_type` VARCHAR(20) NOT NULL DEFAULT 'DIALOGUE' COMMENT '节点类型: START-起始, DIALOGUE-普通对话, BRANCH-分支选项, END-结束',
    `character_id` BIGINT DEFAULT NULL COMMENT '关联角色ID(可空)',
    `speaker` VARCHAR(80) DEFAULT '旁白' COMMENT '说话人名称',
    `emotion` VARCHAR(40) DEFAULT 'normal' COMMENT '表情/立绘差分(normal/happy/angry/sad/surprised)',
    `content` TEXT NOT NULL COMMENT '台词正文内容',
    `next_node_key` VARCHAR(64) DEFAULT NULL COMMENT '默认跳转目标节点Key(用于单链直连或校验悬空目标)',
    `pos_x` DOUBLE DEFAULT 100 COMMENT '流程图画布X坐标',
    `pos_y` DOUBLE DEFAULT 100 COMMENT '流程图画布Y坐标',
    `remark` VARCHAR(255) DEFAULT '' COMMENT '演出/音效备注',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_chapter_node_key` (`chapter_id`, `node_key`),
    KEY `idx_node_chapter` (`chapter_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话节点表(图顶点)';

-- 6. 对话分支连线表 (核心统一数据结构 - 有向边 E)
DROP TABLE IF EXISTS `dialogue_edge`;
CREATE TABLE `dialogue_edge` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '连线ID',
    `chapter_id` BIGINT NOT NULL COMMENT '所属章节ID',
    `source_node_id` BIGINT NOT NULL COMMENT '源节点ID',
    `target_node_id` BIGINT DEFAULT NULL COMMENT '目标节点ID(为空或不存在时触发完整性校验告警)',
    `target_node_key` VARCHAR(64) DEFAULT NULL COMMENT '目标节点Key(冗余记录，便于检测目标缺失)',
    `option_text` VARCHAR(200) DEFAULT '' COMMENT '选项文本(单链剧情可为空，分支剧情为玩家选项文案)',
    `condition_expr` VARCHAR(200) DEFAULT '' COMMENT '触发条件表达式(如 favorability >= 50)',
    `sort_order` INT DEFAULT 1 COMMENT '选项展示顺序',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_edge_chapter` (`chapter_id`),
    KEY `idx_edge_source` (`source_node_id`),
    KEY `idx_edge_target` (`target_node_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话分支连线表(图有向边)';

-- 7. 敏感词词库表 (二期扩展功能)
DROP TABLE IF EXISTS `sensitive_word`;
CREATE TABLE `sensitive_word` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '敏感词ID',
    `word` VARCHAR(100) NOT NULL COMMENT '敏感词内容',
    `level` VARCHAR(20) DEFAULT 'HIGH' COMMENT '级别(HIGH-严禁, MEDIUM-警告, LOW-提示)',
    `category` VARCHAR(50) DEFAULT '通用' COMMENT '分类(违禁/脏话/政治/营销)',
    `replacement` VARCHAR(100) DEFAULT '***' COMMENT '建议替换词',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sensitive_word` (`word`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='敏感词词库表';

-- 8. 章节版本快照表 (二期扩展功能 - 版本记录与回滚)
DROP TABLE IF EXISTS `chapter_version`;
CREATE TABLE `chapter_version` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '版本记录ID',
    `chapter_id` BIGINT NOT NULL COMMENT '所属章节ID',
    `version_no` INT NOT NULL COMMENT '版本号',
    `version_tag` VARCHAR(50) DEFAULT '' COMMENT '版本标签(如 v1.0-初稿)',
    `commit_message` VARCHAR(255) NOT NULL COMMENT '变更说明',
    `snapshot_json` LONGTEXT NOT NULL COMMENT '节点与连线的完整JSON快照',
    `node_count` INT DEFAULT 0 COMMENT '快照节点数',
    `edge_count` INT DEFAULT 0 COMMENT '快照连线数',
    `created_by` VARCHAR(50) DEFAULT '主策划' COMMENT '提交人',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_chapter_version` (`chapter_id`, `version_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='章节版本快照表';

-- 9. 游戏道具图鉴库表 (RPG Maker 风格道具定名 + 双层说明 + 无损双向同步)
DROP TABLE IF EXISTS `game_item`;
CREATE TABLE `game_item` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '道具ID',
    `project_id` BIGINT NOT NULL COMMENT '所属项目ID',
    `item_code` VARCHAR(100) NOT NULL COMMENT '道具唯一编码(程序引用ID)',
    `name` VARCHAR(120) NOT NULL COMMENT '道具标准定名',
    `aliases` VARCHAR(255) DEFAULT '' COMMENT '曾用名/禁用别称(逗号分隔)',
    `category` VARCHAR(40) NOT NULL DEFAULT 'consumable' COMMENT '大类: consumable/equipment/key_item/collectible/stamp',
    `sub_category` VARCHAR(60) DEFAULT '' COMMENT '子槽位或细类',
    `description` TEXT NULL COMMENT '功能或外观说明',
    `flavor_text` TEXT NULL COMMENT '世界观风味寄语/剧情说明',
    `shop_flavor_text` TEXT NULL COMMENT '商店货架专属陈列寄语',
    `note_tags` TEXT NULL COMMENT '策划备注与标签(<Note>)',
    `price_gold` INT NULL COMMENT '参考价格/出售金币',
    `stats_summary` VARCHAR(500) DEFAULT '' COMMENT '只读游戏数值摘要',
    `icon_path` VARCHAR(500) DEFAULT '' COMMENT '外部本机图标路径',
    `illustration_path` VARCHAR(500) DEFAULT '' COMMENT '外部本机插画路径',
    `icon_version` CHAR(36) NULL COMMENT '自定义上传图标版本',
    `icon_image` MEDIUMBLOB NULL COMMENT '自定义上传图标二进制',
    `source_file` VARCHAR(500) DEFAULT '' COMMENT '绑定的外部 JSON/CSV 文件路径',
    `shop_source_file` VARCHAR(500) DEFAULT '' COMMENT '关联的外部商店 JSON 文件路径',
    `source_meta_json` TEXT NULL COMMENT '外部文件原位无损写回元数据',
    `auto_writeback` TINYINT NOT NULL DEFAULT 1 COMMENT '是否自动无损写回原文件',
    `last_sync_status` VARCHAR(40) DEFAULT 'LOCAL' COMMENT '同步状态',
    `last_sync_message` VARCHAR(500) DEFAULT '' COMMENT '同步说明',
    `sort_order` INT NOT NULL DEFAULT 2147483647 COMMENT '排序序号',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_project_item_code` (`project_id`, `item_code`),
    KEY `idx_item_project_sort` (`project_id`, `sort_order`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏道具图鉴库表';

-- ============================================================================
-- 初始化演示数据 (完整展示: 线性单链 + 树形分支 + 汇合剧情)
-- ============================================================================

INSERT INTO `sys_project` (`id`, `name`, `code`, `description`, `genre`, `status`, `created_by`) VALUES
(1, '星穹遗迹：失落纪元', 'STAR_RELIC', '一款架空奇幻题材的回合制角色扮演游戏，围绕古代星核遗迹展开多分支探索剧情。', 'RPG', 1, '张策划'),
(2, '雾都侦探录', 'MIST_DETECTIVE', '维多利亚风格悬疑推理文字冒险游戏，包含大量证词分歧与多结局汇合。', 'AVG', 1, '李文案');

INSERT INTO `game_character` (`id`, `project_id`, `char_code`, `name`, `role_type`, `avatar_color`, `personality`, `description`) VALUES
(1, 1, 'CHAR_PROTAG', '林夜', '主角', '#409EFF', '冷静果断，略带吐槽属性', '年轻的星象学徒，持有残缺的星核罗盘。'),
(2, 1, 'CHAR_LYRA', '莉拉', '同伴', '#67C23A', '热情直率，擅长机关术', '遗迹探索协会的资深考古队员，熟悉古代符文。'),
(3, 1, 'CHAR_GUARD', '古代守卫', 'NPC', '#E6A23C', '古板威严，按指令行事', '沉睡千年的构装体守卫，负责考验进入星核大厅的来访者。'),
(4, 1, 'CHAR_NARRATOR', '旁白', '旁白', '#909399', '客观沉稳，营造氛围', '场景描写与系统提示旁白。');

INSERT INTO `game_glossary` (`id`, `project_id`, `term`, `aliases`, `category`, `definition`) VALUES
(1, 1, '星核', '星之核心,星辰核', '世界观', '古代文明遗留的高能晶石装置，是维系浮空遗迹运转的能量中枢。'),
(2, 1, '星象罗盘', '星盘,导航仪', '道具', '主角林夜随身携带的遗物，可感应附近星核碎片的空间波动。'),
(3, 1, '遗迹探索协会', '考古会,探索团', '组织', '由帝国学者与冒险者组成的民间学术组织，致力于发掘古代文明。');

INSERT INTO `dialogue_chapter` (`id`, `project_id`, `chapter_code`, `title`, `summary`, `sort_order`, `entry_node_id`, `version_no`) VALUES
(1, 1, 'CH01', '第一章：星核遗迹的入口', '林夜与莉拉抵达沉没神殿大门，面对苏醒的古代守卫，玩家可选择武力突破、符文交涉或绕道潜行，最终在星核大厅汇合。', 1, 1, 2),
(2, 1, 'CH02', '第二章：回响大厅的抉择', '深入遗迹中层，探索古代星象仪的秘密（含测试用完整性异常节点）。', 2, 10, 1);

-- 第一章节点: 展示 START -> 线性单链 -> BRANCH 分支 -> 不同路径 -> 汇合节点 -> END
INSERT INTO `dialogue_node` (`id`, `chapter_id`, `node_key`, `node_type`, `character_id`, `speaker`, `emotion`, `content`, `next_node_key`, `pos_x`, `pos_y`, `remark`) VALUES
(1, 1, 'N001', 'START', 4, '旁白', 'normal', '幽暗的石阶尽头，一扇刻满星轨符文的青铜巨门缓缓浮现，空气中弥漫着星核共鸣的低鸣。', 'N002', 80, 220, 'BGM: 遗迹探险'),
(2, 1, 'N002', 'DIALOGUE', 2, '莉拉', 'surprised', '快看！那就是传说中的星核密室大门，星象罗盘的指针都在剧烈震动了！', 'N003', 360, 220, '特效: 罗盘发光'),
(3, 1, 'N003', 'BRANCH', 3, '古代守卫', 'angry', '外来者止步。未经星象议会许可，擅闯遗迹者将被视为入侵者。请表明你们的来意。', NULL, 640, 220, '守卫苏醒动画'),
(4, 1, 'N004', 'DIALOGUE', 1, '林夜', 'normal', '我们持有星象罗盘，受遗迹探索协会委托前来修复失控的星核。', 'N007', 960, 60, '路线A: 交涉成功'),
(5, 1, 'N005', 'DIALOGUE', 2, '莉拉', 'angry', '废话少说，这台老古董已经逻辑错乱了，林夜，掩护我破坏它的核心回路！', 'N007', 960, 220, '路线B: 触发战斗'),
(6, 1, 'N006', 'DIALOGUE', 1, '林夜', 'normal', '先别惊动它，左侧通风管道足够我们绕过去，莉拉跟紧我。', 'N007', 960, 380, '路线C: 潜行绕行'),
(7, 1, 'N007', 'DIALOGUE', 4, '旁白', 'normal', '无论经过怎样的波折，两人终于穿过青铜巨门，踏入了璀璨夺目的星核中央大厅。', 'N008', 1280, 220, '三线汇合节点'),
(8, 1, 'N008', 'END', 2, '莉拉', 'happy', '我们成功进来了！看中央祭坛上的星核，它还在运转……真正的调查现在才开始。', NULL, 1560, 220, '第一章结束');

-- 第一章连线
INSERT INTO `dialogue_edge` (`id`, `chapter_id`, `source_node_id`, `target_node_id`, `target_node_key`, `option_text`, `condition_expr`, `sort_order`) VALUES
(1, 1, 1, 2, 'N002', '', '', 1),
(2, 1, 2, 3, 'N003', '', '', 1),
(3, 1, 3, 4, 'N004', '出示星象罗盘并和平交涉', 'has_item("compass")', 1),
(4, 1, 3, 5, 'N005', '直接拔剑迎战古代守卫', '', 2),
(5, 1, 3, 6, 'N006', '寻找侧翼通道潜行绕过', 'agility >= 15', 3),
(6, 1, 4, 7, 'N007', '', '', 1),
(7, 1, 5, 7, 'N007', '', '', 1),
(8, 1, 6, 7, 'N007', '', '', 1),
(9, 1, 7, 8, 'N008', '', '', 1);

-- 第二章节点: 故意包含 1个循环、2个无有效出口的非结束节点、1个悬空跳转目标，便于演示完整性检查功能
INSERT INTO `dialogue_node` (`id`, `chapter_id`, `node_key`, `node_type`, `character_id`, `speaker`, `emotion`, `content`, `next_node_key`, `pos_x`, `pos_y`, `remark`) VALUES
(10, 2, 'C2_001', 'START', 1, '林夜', 'normal', '大厅四周回荡着奇怪的回声，这里似乎存在时间循环装置。', 'C2_002', 80, 180, ''),
(11, 2, 'C2_002', 'BRANCH', 2, '莉拉', 'surprised', '小心！前面的符文石碑有两条通道，我们要往哪边走？', NULL, 380, 180, ''),
(12, 2, 'C2_003', 'DIALOGUE', 1, '林夜', 'normal', '这条通道又把我们带回了石碑前面……果然是循环陷阱！', 'C2_002', 700, 80, '故意构成循环'),
(13, 2, 'C2_004', 'DIALOGUE', 2, '莉拉', 'sad', '这里是一条没有出口的死胡同，而且我忘记配置下一句台词了。', NULL, 700, 280, '故意构成无出口死节点'),
(14, 2, 'C2_005', 'DIALOGUE', 4, '旁白', 'normal', '一段尚未接入主线的隐藏彩蛋台词，目标指向不存在的节点。', 'C2_999', 380, 380, '孤立节点+无效跳转目标');

INSERT INTO `dialogue_edge` (`id`, `chapter_id`, `source_node_id`, `target_node_id`, `target_node_key`, `option_text`, `condition_expr`, `sort_order`) VALUES
(10, 2, 10, 11, 'C2_002', '', '', 1),
(11, 2, 11, 12, 'C2_003', '走左侧发光走廊', '', 1),
(12, 2, 12, 11, 'C2_002', '被迫折返', '', 1),
(13, 2, 11, 13, 'C2_004', '走右侧暗门', '', 2),
(14, 2, 14, NULL, 'C2_999', '前往未实装节点', '', 1);

-- 敏感词初始数据
INSERT INTO `sensitive_word` (`word`, `level`, `category`, `replacement`) VALUES
('暴力血腥', 'HIGH', '违禁', '激烈战斗'),
('赌博', 'HIGH', '违禁', '博弈'),
('傻瓜', 'LOW', '脏话', '笨蛋'),
('外挂', 'MEDIUM', '违规', '异常程序'),
('充钱', 'LOW', '营销', '获取资源');
