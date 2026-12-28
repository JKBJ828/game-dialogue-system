-- 仅供已有库执行一次。新库已包含这些字段，勿用 init.sql 覆盖现有数据。
ALTER TABLE game_character
    ADD COLUMN portrait TINYINT UNSIGNED NULL COMMENT '角色头像序号 0 至 8',
    ADD COLUMN keywords VARCHAR(255) NULL COMMENT '角色检索关键词',
    ADD COLUMN relationships TEXT NULL COMMENT '人物关系',
    ADD COLUMN sample_dialogue TEXT NULL COMMENT '示例台词';
