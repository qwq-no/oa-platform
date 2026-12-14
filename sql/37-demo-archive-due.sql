-- =============================================================
-- 37-demo-archive-due.sql（B83 的到期演示档案，B85 从 30-demo-data.sql 拆出）
-- 由 .run/gen-demo-data.py 生成，勿手改；重跑脚本即可再生成。
--
-- 为什么单独成文件：
--   doc_archive 在 33-doc-archive.sql 才建表，而 initdb 按文件名顺序执行 *.sql；
--   这段留在 30 里就会在建表之前 INSERT —— 实测 ERROR 1146 (42S02)，且整个 initdb 中断，
--   31–36 一个都不跑。编号 37 > 36 才保证建表在前。
--   （不能把 30 整体改名/后移：31-leave-loop.sql 的额度回填依赖 30 的请假数据先入库。）
--
-- 内容：一条 30 天内到期的档案。现在归档到期日全在 2036 年，「到期扫描」永远 0 份，
--       看不出自动提醒，所以造这一条（B83）。
-- 幂等：按 archive_no 判重；file_id=6（weituoshu-1-stamped.pdf）已存在且未被归档，
--       不新建 doc_file；末尾只把这条演示行放回「未提醒」，重跑可再演一次。
-- =============================================================

SET NAMES utf8mb4;

INSERT INTO doc_archive (archive_no, file_id, title, category, generated_by,
                         retention_years, due_date, status, created_at, updated_at)
SELECT 'DJ-2026-900001', 6, '演示：档案到期提醒（30 天内）', 'DJ', 'system',
       1, DATE_ADD(CURDATE(), INTERVAL 30 DAY), 'archived',
       DATE_SUB(NOW(), INTERVAL 11 MONTH), NOW()
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM doc_archive WHERE archive_no = 'DJ-2026-900001')
  AND EXISTS (SELECT 1 FROM doc_file WHERE id = 6);

-- 重放时把这条演示档案放回「未提醒」，reset 后「到期扫描」能再演一次（通知表已被 reset 清空）
UPDATE doc_archive SET notified_at = NULL
WHERE archive_no = 'DJ-2026-900001' AND generated_by = 'system';

