-- =============================================================
-- 41-notification-biz.sql（B109：通知关联业务单 + 审批后自动已读）
--
-- 口径（plans/109）：
--   * notification 增加 biz_type/biz_id，老数据保持 NULL；
--   * 值域：leave_approval（请假待审批，发给审批人）/ leave_result（请假审批通过，发给申请人）；
--   * 只加列，不改角色/菜单/权限数据，不加索引（按业务单已读的 UPDATE 走现有主键 + 子查询）。
--
-- 可重放：逐列查 information_schema.COLUMNS，不存在才 PREPARE 执行 ALTER；连跑两次 exit=0。
-- =============================================================

SET NAMES utf8mb4;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification ADD COLUMN biz_type VARCHAR(32) NULL COMMENT ''业务关联类型：leave_approval/leave_result；NULL=普通通知'' AFTER type',
    'SELECT ''biz_type 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notification' AND COLUMN_NAME = 'biz_type');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = (SELECT IF(COUNT(*) = 0,
    'ALTER TABLE notification ADD COLUMN biz_id VARCHAR(64) NULL COMMENT ''业务单 id（请假单 id）'' AFTER biz_type',
    'SELECT ''biz_id 已存在''')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notification' AND COLUMN_NAME = 'biz_id');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 自检（只读，打印给迁移记录用）
SELECT 'notification +2 列' AS item,
       (SELECT COUNT(*) FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notification'
           AND COLUMN_NAME IN ('biz_type', 'biz_id')) AS cnt;
SELECT 'notification 总行数（迁移前后应不变）' AS item, COUNT(*) AS cnt
  FROM notification;
