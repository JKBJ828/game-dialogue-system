-- 已有数据的 MySQL 8.0 实例使用。先备份，连接目标库并暂停快照写入。
-- 先执行下列只读检查。若有重复版本号，人工核对历史记录，避免误删快照。
SELECT chapter_id, version_no, COUNT(*) AS occurrences
FROM chapter_version
GROUP BY chapter_id, version_no
HAVING COUNT(*) > 1;

SHOW INDEX FROM chapter_version;

-- 仅当没有重复项，且还没有 (chapter_id, version_no) 联合唯一索引时，
-- 单独执行下列语句。保留已有索引，不改动快照内容。新建库无须执行。
-- ALTER TABLE chapter_version ADD UNIQUE KEY uk_chapter_version (chapter_id, version_no);
