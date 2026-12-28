-- 已有库只需执行一次，不重写原有角色或图片。
ALTER TABLE game_character ADD COLUMN sort_order INT NOT NULL DEFAULT 2147483647 COMMENT '角色卡显示顺序，未排序及新角色按ID追加';
