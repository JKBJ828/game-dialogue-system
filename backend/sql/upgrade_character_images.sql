-- 已有角色卡的旧库仅需执行一次。新库已包含这些列。
ALTER TABLE game_character
    ADD COLUMN avatar_version CHAR(36) NULL COMMENT '自定义头像版本',
    ADD COLUMN sprite_version CHAR(36) NULL COMMENT '角色立绘版本',
    ADD COLUMN avatar_image MEDIUMBLOB NULL COMMENT '自定义头像 PNG 或 JPEG',
    ADD COLUMN sprite_image MEDIUMBLOB NULL COMMENT '角色立绘 PNG 或 JPEG';
