-- 30-demo-data.sql
-- 58 演示数据（金字塔组织 + 业务数据，全部日期相对 CURDATE()/NOW()）
-- 由 .run/gen-demo-data.py 生成，勿手改；重跑脚本即可再生成。
--
-- 口径：
--   * 演示账号 EMP9001–EMP9112（5 名新组长 + 107 名组员），初始密码 123456；
--   * 新增 5 个组节点 d18–d22，把组补齐到 15 个；现有 d1–d17 与真实演示账号不动；
--   * 请假 120 条（通过 72 / 待审批 30 / 驳回 18），近 90 天；
--   * 考勤：每组 3 人 × 近 30 天的 20 个工作日，漏卡约 10%；
--   * 通知 8 条（近 14 天），其中 3 条未读（制造红点）。
--   * 档案 1 条 30 天内到期（DJ-2026-900001，仅演示用），让「到期扫描」能真的发提醒（B83）。
-- 可重放：全部 INSERT ... ON DUPLICATE KEY UPDATE；考勤因唯一键含日期，先按 demo 前缀清一次再插。
-- 差异：生成器只写 demo-* 行，不删不改任何现有真实账号（EMP0001–EMP0035）与其业务数据。

SET NAMES utf8mb4;

-- ============================================================
-- ① 组织结构：新增 5 个组节点，补齐到 15 个组（现有 d1–d17 不动）
-- ============================================================
INSERT INTO sys_department (id, name, parent_id, sort_order, manager_id, status, created_at, updated_at)
VALUES
  ('d18', '数据平台组', 'd6', 4, 'demo-e-9001', 1, NOW(), NOW()),
  ('d19', '客户服务组', 'd10', 4, 'demo-e-9002', 1, NOW(), NOW()),
  ('d20', '后勤保障组', 'd17', 1, 'demo-e-9003', 1, NOW(), NOW()),
  ('d21', '安全保卫组', 'd17', 2, 'demo-e-9004', 1, NOW(), NOW()),
  ('d22', '车队管理组', 'd17', 3, 'demo-e-9005', 1, NOW(), NOW())
ON DUPLICATE KEY UPDATE name = VALUES(name), parent_id = VALUES(parent_id),
  sort_order = VALUES(sort_order), manager_id = VALUES(manager_id), status = VALUES(status);

-- ============================================================
-- ② 演示账号（username = employee_no = EMP9xxx，密码 123456）
-- ============================================================
INSERT INTO sys_user (id, username, password_hash, failed_login_count, is_active, created_at, updated_at)
VALUES
  ('demo-u-9001', 'EMP9001', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9002', 'EMP9002', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9003', 'EMP9003', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9004', 'EMP9004', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9005', 'EMP9005', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9006', 'EMP9006', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9007', 'EMP9007', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9008', 'EMP9008', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9009', 'EMP9009', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9010', 'EMP9010', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9011', 'EMP9011', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9012', 'EMP9012', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9013', 'EMP9013', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9014', 'EMP9014', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9015', 'EMP9015', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9016', 'EMP9016', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9017', 'EMP9017', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9018', 'EMP9018', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9019', 'EMP9019', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9020', 'EMP9020', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9021', 'EMP9021', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9022', 'EMP9022', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9023', 'EMP9023', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9024', 'EMP9024', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9025', 'EMP9025', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9026', 'EMP9026', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9027', 'EMP9027', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9028', 'EMP9028', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9029', 'EMP9029', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9030', 'EMP9030', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9031', 'EMP9031', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9032', 'EMP9032', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9033', 'EMP9033', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9034', 'EMP9034', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9035', 'EMP9035', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9036', 'EMP9036', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9037', 'EMP9037', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9038', 'EMP9038', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9039', 'EMP9039', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9040', 'EMP9040', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9041', 'EMP9041', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9042', 'EMP9042', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9043', 'EMP9043', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9044', 'EMP9044', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9045', 'EMP9045', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9046', 'EMP9046', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9047', 'EMP9047', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9048', 'EMP9048', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9049', 'EMP9049', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9050', 'EMP9050', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9051', 'EMP9051', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9052', 'EMP9052', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9053', 'EMP9053', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9054', 'EMP9054', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9055', 'EMP9055', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9056', 'EMP9056', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9057', 'EMP9057', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9058', 'EMP9058', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9059', 'EMP9059', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9060', 'EMP9060', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9061', 'EMP9061', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9062', 'EMP9062', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9063', 'EMP9063', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9064', 'EMP9064', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9065', 'EMP9065', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9066', 'EMP9066', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9067', 'EMP9067', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9068', 'EMP9068', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9069', 'EMP9069', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9070', 'EMP9070', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9071', 'EMP9071', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9072', 'EMP9072', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9073', 'EMP9073', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9074', 'EMP9074', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9075', 'EMP9075', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9076', 'EMP9076', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9077', 'EMP9077', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9078', 'EMP9078', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9079', 'EMP9079', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9080', 'EMP9080', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9081', 'EMP9081', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9082', 'EMP9082', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9083', 'EMP9083', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9084', 'EMP9084', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9085', 'EMP9085', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9086', 'EMP9086', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9087', 'EMP9087', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9088', 'EMP9088', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9089', 'EMP9089', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9090', 'EMP9090', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9091', 'EMP9091', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9092', 'EMP9092', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9093', 'EMP9093', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9094', 'EMP9094', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9095', 'EMP9095', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9096', 'EMP9096', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9097', 'EMP9097', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9098', 'EMP9098', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9099', 'EMP9099', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9100', 'EMP9100', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9101', 'EMP9101', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9102', 'EMP9102', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9103', 'EMP9103', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9104', 'EMP9104', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9105', 'EMP9105', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9106', 'EMP9106', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9107', 'EMP9107', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9108', 'EMP9108', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9109', 'EMP9109', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9110', 'EMP9110', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9111', 'EMP9111', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW()),
  ('demo-u-9112', 'EMP9112', '$2b$10$SeLgW4Vu2mpZnev.jus./uBYfHVv0KElX1Fe0hZZfe0Hvw.Prw3LS', 0, 1, NOW(), NOW())
ON DUPLICATE KEY UPDATE username = VALUES(username), is_active = VALUES(is_active);

-- ============================================================
-- ③ 员工档案（hire_date 相对今天，0–5 年）
-- ============================================================
INSERT INTO sys_employee (id, user_id, department_id, employee_no, real_name, gender,
                          phone, email, position, hire_date, status, created_at, updated_at)
VALUES
  ('demo-e-9001', 'demo-u-9001', 'd18', 'EMP9001', '王子涵', 1, '13900009001', 'emp9001@oa.local', '数据平台组长', DATE_SUB(CURDATE(), INTERVAL 705 DAY), 1, NOW(), NOW()),
  ('demo-e-9002', 'demo-u-9002', 'd19', 'EMP9002', '李子涵', 0, '13900009002', 'emp9002@oa.local', '客户服务组长', DATE_SUB(CURDATE(), INTERVAL 742 DAY), 1, NOW(), NOW()),
  ('demo-e-9003', 'demo-u-9003', 'd20', 'EMP9003', '张子涵', 1, '13900009003', 'emp9003@oa.local', '后勤保障组长', DATE_SUB(CURDATE(), INTERVAL 779 DAY), 1, NOW(), NOW()),
  ('demo-e-9004', 'demo-u-9004', 'd21', 'EMP9004', '刘子涵', 0, '13900009004', 'emp9004@oa.local', '安全保卫组长', DATE_SUB(CURDATE(), INTERVAL 816 DAY), 1, NOW(), NOW()),
  ('demo-e-9005', 'demo-u-9005', 'd22', 'EMP9005', '陈子涵', 1, '13900009005', 'emp9005@oa.local', '车队管理组长', DATE_SUB(CURDATE(), INTERVAL 853 DAY), 1, NOW(), NOW()),
  ('demo-e-9006', 'demo-u-9006', 'd4', 'EMP9006', '王子涵', 1, '13900009006', 'emp9006@oa.local', '人事专员', DATE_SUB(CURDATE(), INTERVAL 890 DAY), 1, NOW(), NOW()),
  ('demo-e-9007', 'demo-u-9007', 'd4', 'EMP9007', '李子涵', 0, '13900009007', 'emp9007@oa.local', '招聘专员', DATE_SUB(CURDATE(), INTERVAL 927 DAY), 1, NOW(), NOW()),
  ('demo-e-9008', 'demo-u-9008', 'd4', 'EMP9008', '张子涵', 1, '13900009008', 'emp9008@oa.local', '薪酬专员', DATE_SUB(CURDATE(), INTERVAL 964 DAY), 1, NOW(), NOW()),
  ('demo-e-9009', 'demo-u-9009', 'd4', 'EMP9009', '刘子涵', 0, '13900009009', 'emp9009@oa.local', '人事专员', DATE_SUB(CURDATE(), INTERVAL 1001 DAY), 1, NOW(), NOW()),
  ('demo-e-9010', 'demo-u-9010', 'd4', 'EMP9010', '陈子涵', 1, '13900009010', 'emp9010@oa.local', '招聘专员', DATE_SUB(CURDATE(), INTERVAL 1038 DAY), 1, NOW(), NOW()),
  ('demo-e-9011', 'demo-u-9011', 'd4', 'EMP9011', '杨子涵', 0, '13900009011', 'emp9011@oa.local', '薪酬专员', DATE_SUB(CURDATE(), INTERVAL 1075 DAY), 1, NOW(), NOW()),
  ('demo-e-9012', 'demo-u-9012', 'd4', 'EMP9012', '黄子涵', 1, '13900009012', 'emp9012@oa.local', '人事专员', DATE_SUB(CURDATE(), INTERVAL 1112 DAY), 1, NOW(), NOW()),
  ('demo-e-9013', 'demo-u-9013', 'd5', 'EMP9013', '赵子涵', 0, '13900009013', 'emp9013@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 1149 DAY), 1, NOW(), NOW()),
  ('demo-e-9014', 'demo-u-9014', 'd5', 'EMP9014', '吴子涵', 1, '13900009014', 'emp9014@oa.local', '资产管理员', DATE_SUB(CURDATE(), INTERVAL 1186 DAY), 1, NOW(), NOW()),
  ('demo-e-9015', 'demo-u-9015', 'd5', 'EMP9015', '周子涵', 0, '13900009015', 'emp9015@oa.local', '行政专员', DATE_SUB(CURDATE(), INTERVAL 1223 DAY), 1, NOW(), NOW()),
  ('demo-e-9016', 'demo-u-9016', 'd5', 'EMP9016', '徐子涵', 1, '13900009016', 'emp9016@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 1260 DAY), 1, NOW(), NOW()),
  ('demo-e-9017', 'demo-u-9017', 'd5', 'EMP9017', '孙子涵', 0, '13900009017', 'emp9017@oa.local', '资产管理员', DATE_SUB(CURDATE(), INTERVAL 1297 DAY), 1, NOW(), NOW()),
  ('demo-e-9018', 'demo-u-9018', 'd5', 'EMP9018', '马子涵', 1, '13900009018', 'emp9018@oa.local', '行政专员', DATE_SUB(CURDATE(), INTERVAL 1334 DAY), 1, NOW(), NOW()),
  ('demo-e-9019', 'demo-u-9019', 'd5', 'EMP9019', '朱子涵', 0, '13900009019', 'emp9019@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 1371 DAY), 1, NOW(), NOW()),
  ('demo-e-9020', 'demo-u-9020', 'd7', 'EMP9020', '胡子涵', 1, '13900009020', 'emp9020@oa.local', '后端工程师', DATE_SUB(CURDATE(), INTERVAL 1408 DAY), 1, NOW(), NOW()),
  ('demo-e-9021', 'demo-u-9021', 'd7', 'EMP9021', '郭子涵', 0, '13900009021', 'emp9021@oa.local', '服务端工程师', DATE_SUB(CURDATE(), INTERVAL 1445 DAY), 1, NOW(), NOW()),
  ('demo-e-9022', 'demo-u-9022', 'd7', 'EMP9022', '何子涵', 1, '13900009022', 'emp9022@oa.local', '后端工程师', DATE_SUB(CURDATE(), INTERVAL 1482 DAY), 1, NOW(), NOW()),
  ('demo-e-9023', 'demo-u-9023', 'd7', 'EMP9023', '高子涵', 0, '13900009023', 'emp9023@oa.local', '服务端工程师', DATE_SUB(CURDATE(), INTERVAL 1519 DAY), 1, NOW(), NOW()),
  ('demo-e-9024', 'demo-u-9024', 'd7', 'EMP9024', '林子涵', 1, '13900009024', 'emp9024@oa.local', '后端工程师', DATE_SUB(CURDATE(), INTERVAL 1556 DAY), 1, NOW(), NOW()),
  ('demo-e-9025', 'demo-u-9025', 'd7', 'EMP9025', '罗子涵', 0, '13900009025', 'emp9025@oa.local', '服务端工程师', DATE_SUB(CURDATE(), INTERVAL 1593 DAY), 1, NOW(), NOW()),
  ('demo-e-9026', 'demo-u-9026', 'd7', 'EMP9026', '郑子涵', 1, '13900009026', 'emp9026@oa.local', '后端工程师', DATE_SUB(CURDATE(), INTERVAL 1630 DAY), 1, NOW(), NOW()),
  ('demo-e-9027', 'demo-u-9027', 'd8', 'EMP9027', '梁子涵', 0, '13900009027', 'emp9027@oa.local', 'Web 前端工程师', DATE_SUB(CURDATE(), INTERVAL 1667 DAY), 1, NOW(), NOW()),
  ('demo-e-9028', 'demo-u-9028', 'd8', 'EMP9028', '谢子涵', 1, '13900009028', 'emp9028@oa.local', '前端工程师', DATE_SUB(CURDATE(), INTERVAL 1704 DAY), 1, NOW(), NOW()),
  ('demo-e-9029', 'demo-u-9029', 'd8', 'EMP9029', '宋子涵', 0, '13900009029', 'emp9029@oa.local', 'Web 前端工程师', DATE_SUB(CURDATE(), INTERVAL 1741 DAY), 1, NOW(), NOW()),
  ('demo-e-9030', 'demo-u-9030', 'd8', 'EMP9030', '唐子涵', 1, '13900009030', 'emp9030@oa.local', '前端工程师', DATE_SUB(CURDATE(), INTERVAL 1778 DAY), 1, NOW(), NOW()),
  ('demo-e-9031', 'demo-u-9031', 'd8', 'EMP9031', '许子涵', 0, '13900009031', 'emp9031@oa.local', 'Web 前端工程师', DATE_SUB(CURDATE(), INTERVAL 1815 DAY), 1, NOW(), NOW()),
  ('demo-e-9032', 'demo-u-9032', 'd8', 'EMP9032', '韩子涵', 1, '13900009032', 'emp9032@oa.local', '前端工程师', DATE_SUB(CURDATE(), INTERVAL 26 DAY), 1, NOW(), NOW()),
  ('demo-e-9033', 'demo-u-9033', 'd8', 'EMP9033', '冯子涵', 0, '13900009033', 'emp9033@oa.local', 'Web 前端工程师', DATE_SUB(CURDATE(), INTERVAL 63 DAY), 1, NOW(), NOW()),
  ('demo-e-9034', 'demo-u-9034', 'd9', 'EMP9034', '邓子涵', 1, '13900009034', 'emp9034@oa.local', '测试工程师', DATE_SUB(CURDATE(), INTERVAL 100 DAY), 1, NOW(), NOW()),
  ('demo-e-9035', 'demo-u-9035', 'd9', 'EMP9035', '曹子涵', 0, '13900009035', 'emp9035@oa.local', '运维工程师', DATE_SUB(CURDATE(), INTERVAL 137 DAY), 1, NOW(), NOW()),
  ('demo-e-9036', 'demo-u-9036', 'd9', 'EMP9036', '王雨桐', 1, '13900009036', 'emp9036@oa.local', '测试工程师', DATE_SUB(CURDATE(), INTERVAL 174 DAY), 1, NOW(), NOW()),
  ('demo-e-9037', 'demo-u-9037', 'd9', 'EMP9037', '李雨桐', 0, '13900009037', 'emp9037@oa.local', '运维工程师', DATE_SUB(CURDATE(), INTERVAL 211 DAY), 1, NOW(), NOW()),
  ('demo-e-9038', 'demo-u-9038', 'd9', 'EMP9038', '张雨桐', 1, '13900009038', 'emp9038@oa.local', '测试工程师', DATE_SUB(CURDATE(), INTERVAL 248 DAY), 1, NOW(), NOW()),
  ('demo-e-9039', 'demo-u-9039', 'd9', 'EMP9039', '刘雨桐', 0, '13900009039', 'emp9039@oa.local', '运维工程师', DATE_SUB(CURDATE(), INTERVAL 285 DAY), 1, NOW(), NOW()),
  ('demo-e-9040', 'demo-u-9040', 'd9', 'EMP9040', '陈雨桐', 1, '13900009040', 'emp9040@oa.local', '测试工程师', DATE_SUB(CURDATE(), INTERVAL 322 DAY), 1, NOW(), NOW()),
  ('demo-e-9041', 'demo-u-9041', 'd11', 'EMP9041', '杨雨桐', 0, '13900009041', 'emp9041@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 359 DAY), 1, NOW(), NOW()),
  ('demo-e-9042', 'demo-u-9042', 'd11', 'EMP9042', '黄雨桐', 1, '13900009042', 'emp9042@oa.local', '销售代表', DATE_SUB(CURDATE(), INTERVAL 396 DAY), 1, NOW(), NOW()),
  ('demo-e-9043', 'demo-u-9043', 'd11', 'EMP9043', '赵雨桐', 0, '13900009043', 'emp9043@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 433 DAY), 1, NOW(), NOW()),
  ('demo-e-9044', 'demo-u-9044', 'd11', 'EMP9044', '吴雨桐', 1, '13900009044', 'emp9044@oa.local', '销售代表', DATE_SUB(CURDATE(), INTERVAL 470 DAY), 1, NOW(), NOW()),
  ('demo-e-9045', 'demo-u-9045', 'd11', 'EMP9045', '周雨桐', 0, '13900009045', 'emp9045@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 507 DAY), 1, NOW(), NOW()),
  ('demo-e-9046', 'demo-u-9046', 'd11', 'EMP9046', '徐雨桐', 1, '13900009046', 'emp9046@oa.local', '销售代表', DATE_SUB(CURDATE(), INTERVAL 544 DAY), 1, NOW(), NOW()),
  ('demo-e-9047', 'demo-u-9047', 'd12', 'EMP9047', '孙雨桐', 0, '13900009047', 'emp9047@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 581 DAY), 1, NOW(), NOW()),
  ('demo-e-9048', 'demo-u-9048', 'd12', 'EMP9048', '马雨桐', 1, '13900009048', 'emp9048@oa.local', '销售代表', DATE_SUB(CURDATE(), INTERVAL 618 DAY), 1, NOW(), NOW()),
  ('demo-e-9049', 'demo-u-9049', 'd12', 'EMP9049', '朱雨桐', 0, '13900009049', 'emp9049@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 655 DAY), 1, NOW(), NOW()),
  ('demo-e-9050', 'demo-u-9050', 'd12', 'EMP9050', '胡雨桐', 1, '13900009050', 'emp9050@oa.local', '销售代表', DATE_SUB(CURDATE(), INTERVAL 692 DAY), 1, NOW(), NOW()),
  ('demo-e-9051', 'demo-u-9051', 'd12', 'EMP9051', '郭雨桐', 0, '13900009051', 'emp9051@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 729 DAY), 1, NOW(), NOW()),
  ('demo-e-9052', 'demo-u-9052', 'd12', 'EMP9052', '何雨桐', 1, '13900009052', 'emp9052@oa.local', '销售代表', DATE_SUB(CURDATE(), INTERVAL 766 DAY), 1, NOW(), NOW()),
  ('demo-e-9053', 'demo-u-9053', 'd12', 'EMP9053', '高雨桐', 0, '13900009053', 'emp9053@oa.local', '客户经理', DATE_SUB(CURDATE(), INTERVAL 803 DAY), 1, NOW(), NOW()),
  ('demo-e-9054', 'demo-u-9054', 'd13', 'EMP9054', '林雨桐', 1, '13900009054', 'emp9054@oa.local', '新媒体运营', DATE_SUB(CURDATE(), INTERVAL 840 DAY), 1, NOW(), NOW()),
  ('demo-e-9055', 'demo-u-9055', 'd13', 'EMP9055', '罗雨桐', 0, '13900009055', 'emp9055@oa.local', '内容编辑', DATE_SUB(CURDATE(), INTERVAL 877 DAY), 1, NOW(), NOW()),
  ('demo-e-9056', 'demo-u-9056', 'd13', 'EMP9056', '郑雨桐', 1, '13900009056', 'emp9056@oa.local', '新媒体运营', DATE_SUB(CURDATE(), INTERVAL 914 DAY), 1, NOW(), NOW()),
  ('demo-e-9057', 'demo-u-9057', 'd13', 'EMP9057', '梁雨桐', 0, '13900009057', 'emp9057@oa.local', '内容编辑', DATE_SUB(CURDATE(), INTERVAL 951 DAY), 1, NOW(), NOW()),
  ('demo-e-9058', 'demo-u-9058', 'd13', 'EMP9058', '谢雨桐', 1, '13900009058', 'emp9058@oa.local', '新媒体运营', DATE_SUB(CURDATE(), INTERVAL 988 DAY), 1, NOW(), NOW()),
  ('demo-e-9059', 'demo-u-9059', 'd13', 'EMP9059', '宋雨桐', 0, '13900009059', 'emp9059@oa.local', '内容编辑', DATE_SUB(CURDATE(), INTERVAL 1025 DAY), 1, NOW(), NOW()),
  ('demo-e-9060', 'demo-u-9060', 'd13', 'EMP9060', '唐雨桐', 1, '13900009060', 'emp9060@oa.local', '新媒体运营', DATE_SUB(CURDATE(), INTERVAL 1062 DAY), 1, NOW(), NOW()),
  ('demo-e-9061', 'demo-u-9061', 'd13', 'EMP9061', '许雨桐', 0, '13900009061', 'emp9061@oa.local', '内容编辑', DATE_SUB(CURDATE(), INTERVAL 1099 DAY), 1, NOW(), NOW()),
  ('demo-e-9062', 'demo-u-9062', 'd15', 'EMP9062', '韩雨桐', 1, '13900009062', 'emp9062@oa.local', '会计', DATE_SUB(CURDATE(), INTERVAL 1136 DAY), 1, NOW(), NOW()),
  ('demo-e-9063', 'demo-u-9063', 'd15', 'EMP9063', '冯雨桐', 0, '13900009063', 'emp9063@oa.local', '核算员', DATE_SUB(CURDATE(), INTERVAL 1173 DAY), 1, NOW(), NOW()),
  ('demo-e-9064', 'demo-u-9064', 'd15', 'EMP9064', '邓雨桐', 1, '13900009064', 'emp9064@oa.local', '会计', DATE_SUB(CURDATE(), INTERVAL 1210 DAY), 1, NOW(), NOW()),
  ('demo-e-9065', 'demo-u-9065', 'd15', 'EMP9065', '曹雨桐', 0, '13900009065', 'emp9065@oa.local', '核算员', DATE_SUB(CURDATE(), INTERVAL 1247 DAY), 1, NOW(), NOW()),
  ('demo-e-9066', 'demo-u-9066', 'd15', 'EMP9066', '王浩然', 1, '13900009066', 'emp9066@oa.local', '会计', DATE_SUB(CURDATE(), INTERVAL 1284 DAY), 1, NOW(), NOW()),
  ('demo-e-9067', 'demo-u-9067', 'd15', 'EMP9067', '李浩然', 0, '13900009067', 'emp9067@oa.local', '核算员', DATE_SUB(CURDATE(), INTERVAL 1321 DAY), 1, NOW(), NOW()),
  ('demo-e-9068', 'demo-u-9068', 'd15', 'EMP9068', '张浩然', 1, '13900009068', 'emp9068@oa.local', '会计', DATE_SUB(CURDATE(), INTERVAL 1358 DAY), 1, NOW(), NOW()),
  ('demo-e-9069', 'demo-u-9069', 'd16', 'EMP9069', '刘浩然', 0, '13900009069', 'emp9069@oa.local', '薪资专员', DATE_SUB(CURDATE(), INTERVAL 1395 DAY), 1, NOW(), NOW()),
  ('demo-e-9070', 'demo-u-9070', 'd16', 'EMP9070', '陈浩然', 1, '13900009070', 'emp9070@oa.local', '出纳', DATE_SUB(CURDATE(), INTERVAL 1432 DAY), 1, NOW(), NOW()),
  ('demo-e-9071', 'demo-u-9071', 'd16', 'EMP9071', '杨浩然', 0, '13900009071', 'emp9071@oa.local', '薪资专员', DATE_SUB(CURDATE(), INTERVAL 1469 DAY), 1, NOW(), NOW()),
  ('demo-e-9072', 'demo-u-9072', 'd16', 'EMP9072', '黄浩然', 1, '13900009072', 'emp9072@oa.local', '出纳', DATE_SUB(CURDATE(), INTERVAL 1506 DAY), 1, NOW(), NOW()),
  ('demo-e-9073', 'demo-u-9073', 'd16', 'EMP9073', '赵浩然', 0, '13900009073', 'emp9073@oa.local', '薪资专员', DATE_SUB(CURDATE(), INTERVAL 1543 DAY), 1, NOW(), NOW()),
  ('demo-e-9074', 'demo-u-9074', 'd16', 'EMP9074', '吴浩然', 1, '13900009074', 'emp9074@oa.local', '出纳', DATE_SUB(CURDATE(), INTERVAL 1580 DAY), 1, NOW(), NOW()),
  ('demo-e-9075', 'demo-u-9075', 'd16', 'EMP9075', '周浩然', 0, '13900009075', 'emp9075@oa.local', '薪资专员', DATE_SUB(CURDATE(), INTERVAL 1617 DAY), 1, NOW(), NOW()),
  ('demo-e-9076', 'demo-u-9076', 'd18', 'EMP9076', '徐浩然', 1, '13900009076', 'emp9076@oa.local', '数据工程师', DATE_SUB(CURDATE(), INTERVAL 1654 DAY), 1, NOW(), NOW()),
  ('demo-e-9077', 'demo-u-9077', 'd18', 'EMP9077', '孙浩然', 0, '13900009077', 'emp9077@oa.local', '数据开发工程师', DATE_SUB(CURDATE(), INTERVAL 1691 DAY), 1, NOW(), NOW()),
  ('demo-e-9078', 'demo-u-9078', 'd18', 'EMP9078', '马浩然', 1, '13900009078', 'emp9078@oa.local', '数据工程师', DATE_SUB(CURDATE(), INTERVAL 1728 DAY), 1, NOW(), NOW()),
  ('demo-e-9079', 'demo-u-9079', 'd18', 'EMP9079', '朱浩然', 0, '13900009079', 'emp9079@oa.local', '数据开发工程师', DATE_SUB(CURDATE(), INTERVAL 1765 DAY), 1, NOW(), NOW()),
  ('demo-e-9080', 'demo-u-9080', 'd18', 'EMP9080', '胡浩然', 1, '13900009080', 'emp9080@oa.local', '数据工程师', DATE_SUB(CURDATE(), INTERVAL 1802 DAY), 1, NOW(), NOW()),
  ('demo-e-9081', 'demo-u-9081', 'd18', 'EMP9081', '郭浩然', 0, '13900009081', 'emp9081@oa.local', '数据开发工程师', DATE_SUB(CURDATE(), INTERVAL 13 DAY), 1, NOW(), NOW()),
  ('demo-e-9082', 'demo-u-9082', 'd18', 'EMP9082', '何浩然', 1, '13900009082', 'emp9082@oa.local', '数据工程师', DATE_SUB(CURDATE(), INTERVAL 50 DAY), 1, NOW(), NOW()),
  ('demo-e-9083', 'demo-u-9083', 'd18', 'EMP9083', '高浩然', 0, '13900009083', 'emp9083@oa.local', '数据开发工程师', DATE_SUB(CURDATE(), INTERVAL 87 DAY), 1, NOW(), NOW()),
  ('demo-e-9084', 'demo-u-9084', 'd19', 'EMP9084', '林浩然', 1, '13900009084', 'emp9084@oa.local', '客服专员', DATE_SUB(CURDATE(), INTERVAL 124 DAY), 1, NOW(), NOW()),
  ('demo-e-9085', 'demo-u-9085', 'd19', 'EMP9085', '罗浩然', 0, '13900009085', 'emp9085@oa.local', '售后专员', DATE_SUB(CURDATE(), INTERVAL 161 DAY), 1, NOW(), NOW()),
  ('demo-e-9086', 'demo-u-9086', 'd19', 'EMP9086', '郑浩然', 1, '13900009086', 'emp9086@oa.local', '客服专员', DATE_SUB(CURDATE(), INTERVAL 198 DAY), 1, NOW(), NOW()),
  ('demo-e-9087', 'demo-u-9087', 'd19', 'EMP9087', '梁浩然', 0, '13900009087', 'emp9087@oa.local', '售后专员', DATE_SUB(CURDATE(), INTERVAL 235 DAY), 1, NOW(), NOW()),
  ('demo-e-9088', 'demo-u-9088', 'd19', 'EMP9088', '谢浩然', 1, '13900009088', 'emp9088@oa.local', '客服专员', DATE_SUB(CURDATE(), INTERVAL 272 DAY), 1, NOW(), NOW()),
  ('demo-e-9089', 'demo-u-9089', 'd19', 'EMP9089', '宋浩然', 0, '13900009089', 'emp9089@oa.local', '售后专员', DATE_SUB(CURDATE(), INTERVAL 309 DAY), 1, NOW(), NOW()),
  ('demo-e-9090', 'demo-u-9090', 'd19', 'EMP9090', '唐浩然', 1, '13900009090', 'emp9090@oa.local', '客服专员', DATE_SUB(CURDATE(), INTERVAL 346 DAY), 1, NOW(), NOW()),
  ('demo-e-9091', 'demo-u-9091', 'd19', 'EMP9091', '许浩然', 0, '13900009091', 'emp9091@oa.local', '售后专员', DATE_SUB(CURDATE(), INTERVAL 383 DAY), 1, NOW(), NOW()),
  ('demo-e-9092', 'demo-u-9092', 'd20', 'EMP9092', '韩浩然', 1, '13900009092', 'emp9092@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 420 DAY), 1, NOW(), NOW()),
  ('demo-e-9093', 'demo-u-9093', 'd20', 'EMP9093', '冯浩然', 0, '13900009093', 'emp9093@oa.local', '物业管理员', DATE_SUB(CURDATE(), INTERVAL 457 DAY), 1, NOW(), NOW()),
  ('demo-e-9094', 'demo-u-9094', 'd20', 'EMP9094', '邓浩然', 1, '13900009094', 'emp9094@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 494 DAY), 1, NOW(), NOW()),
  ('demo-e-9095', 'demo-u-9095', 'd20', 'EMP9095', '曹浩然', 0, '13900009095', 'emp9095@oa.local', '物业管理员', DATE_SUB(CURDATE(), INTERVAL 531 DAY), 1, NOW(), NOW()),
  ('demo-e-9096', 'demo-u-9096', 'd20', 'EMP9096', '王欣怡', 1, '13900009096', 'emp9096@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 568 DAY), 1, NOW(), NOW()),
  ('demo-e-9097', 'demo-u-9097', 'd20', 'EMP9097', '李欣怡', 0, '13900009097', 'emp9097@oa.local', '物业管理员', DATE_SUB(CURDATE(), INTERVAL 605 DAY), 1, NOW(), NOW()),
  ('demo-e-9098', 'demo-u-9098', 'd20', 'EMP9098', '张欣怡', 1, '13900009098', 'emp9098@oa.local', '后勤专员', DATE_SUB(CURDATE(), INTERVAL 642 DAY), 1, NOW(), NOW()),
  ('demo-e-9099', 'demo-u-9099', 'd21', 'EMP9099', '刘欣怡', 0, '13900009099', 'emp9099@oa.local', '消防管理员', DATE_SUB(CURDATE(), INTERVAL 679 DAY), 1, NOW(), NOW()),
  ('demo-e-9100', 'demo-u-9100', 'd21', 'EMP9100', '陈欣怡', 1, '13900009100', 'emp9100@oa.local', '安保专员', DATE_SUB(CURDATE(), INTERVAL 716 DAY), 1, NOW(), NOW()),
  ('demo-e-9101', 'demo-u-9101', 'd21', 'EMP9101', '杨欣怡', 0, '13900009101', 'emp9101@oa.local', '消防管理员', DATE_SUB(CURDATE(), INTERVAL 753 DAY), 1, NOW(), NOW()),
  ('demo-e-9102', 'demo-u-9102', 'd21', 'EMP9102', '黄欣怡', 1, '13900009102', 'emp9102@oa.local', '安保专员', DATE_SUB(CURDATE(), INTERVAL 790 DAY), 1, NOW(), NOW()),
  ('demo-e-9103', 'demo-u-9103', 'd21', 'EMP9103', '赵欣怡', 0, '13900009103', 'emp9103@oa.local', '消防管理员', DATE_SUB(CURDATE(), INTERVAL 827 DAY), 1, NOW(), NOW()),
  ('demo-e-9104', 'demo-u-9104', 'd21', 'EMP9104', '吴欣怡', 1, '13900009104', 'emp9104@oa.local', '安保专员', DATE_SUB(CURDATE(), INTERVAL 864 DAY), 1, NOW(), NOW()),
  ('demo-e-9105', 'demo-u-9105', 'd21', 'EMP9105', '周欣怡', 0, '13900009105', 'emp9105@oa.local', '消防管理员', DATE_SUB(CURDATE(), INTERVAL 901 DAY), 1, NOW(), NOW()),
  ('demo-e-9106', 'demo-u-9106', 'd22', 'EMP9106', '徐欣怡', 1, '13900009106', 'emp9106@oa.local', '驾驶员', DATE_SUB(CURDATE(), INTERVAL 938 DAY), 1, NOW(), NOW()),
  ('demo-e-9107', 'demo-u-9107', 'd22', 'EMP9107', '孙欣怡', 0, '13900009107', 'emp9107@oa.local', '车辆管理员', DATE_SUB(CURDATE(), INTERVAL 975 DAY), 1, NOW(), NOW()),
  ('demo-e-9108', 'demo-u-9108', 'd22', 'EMP9108', '马欣怡', 1, '13900009108', 'emp9108@oa.local', '驾驶员', DATE_SUB(CURDATE(), INTERVAL 1012 DAY), 1, NOW(), NOW()),
  ('demo-e-9109', 'demo-u-9109', 'd22', 'EMP9109', '朱欣怡', 0, '13900009109', 'emp9109@oa.local', '车辆管理员', DATE_SUB(CURDATE(), INTERVAL 1049 DAY), 1, NOW(), NOW()),
  ('demo-e-9110', 'demo-u-9110', 'd22', 'EMP9110', '胡欣怡', 1, '13900009110', 'emp9110@oa.local', '驾驶员', DATE_SUB(CURDATE(), INTERVAL 1086 DAY), 1, NOW(), NOW()),
  ('demo-e-9111', 'demo-u-9111', 'd22', 'EMP9111', '郭欣怡', 0, '13900009111', 'emp9111@oa.local', '车辆管理员', DATE_SUB(CURDATE(), INTERVAL 1123 DAY), 1, NOW(), NOW()),
  ('demo-e-9112', 'demo-u-9112', 'd22', 'EMP9112', '何欣怡', 1, '13900009112', 'emp9112@oa.local', '驾驶员', DATE_SUB(CURDATE(), INTERVAL 1160 DAY), 1, NOW(), NOW())
ON DUPLICATE KEY UPDATE department_id = VALUES(department_id), real_name = VALUES(real_name),
  gender = VALUES(gender), phone = VALUES(phone), email = VALUES(email),
  position = VALUES(position), hire_date = VALUES(hire_date), status = VALUES(status);

-- ============================================================
-- ④ 汇报关系（新组长 → 部门负责人；组员 → 组长）
-- ============================================================
INSERT INTO employee_report_relation (id, superior_id, subordinate_id, created_at)
VALUES
  ('demo-rr-9001', 'e9', 'demo-e-9001', NOW()),
  ('demo-rr-9002', 'e16', 'demo-e-9002', NOW()),
  ('demo-rr-9003', 'e27', 'demo-e-9003', NOW()),
  ('demo-rr-9004', 'e27', 'demo-e-9004', NOW()),
  ('demo-rr-9005', 'e27', 'demo-e-9005', NOW()),
  ('demo-rr-9006', 'e5', 'demo-e-9006', NOW()),
  ('demo-rr-9007', 'e5', 'demo-e-9007', NOW()),
  ('demo-rr-9008', 'e5', 'demo-e-9008', NOW()),
  ('demo-rr-9009', 'e5', 'demo-e-9009', NOW()),
  ('demo-rr-9010', 'e5', 'demo-e-9010', NOW()),
  ('demo-rr-9011', 'e5', 'demo-e-9011', NOW()),
  ('demo-rr-9012', 'e5', 'demo-e-9012', NOW()),
  ('demo-rr-9013', 'e7', 'demo-e-9013', NOW()),
  ('demo-rr-9014', 'e7', 'demo-e-9014', NOW()),
  ('demo-rr-9015', 'e7', 'demo-e-9015', NOW()),
  ('demo-rr-9016', 'e7', 'demo-e-9016', NOW()),
  ('demo-rr-9017', 'e7', 'demo-e-9017', NOW()),
  ('demo-rr-9018', 'e7', 'demo-e-9018', NOW()),
  ('demo-rr-9019', 'e7', 'demo-e-9019', NOW()),
  ('demo-rr-9020', 'e10', 'demo-e-9020', NOW()),
  ('demo-rr-9021', 'e10', 'demo-e-9021', NOW()),
  ('demo-rr-9022', 'e10', 'demo-e-9022', NOW()),
  ('demo-rr-9023', 'e10', 'demo-e-9023', NOW()),
  ('demo-rr-9024', 'e10', 'demo-e-9024', NOW()),
  ('demo-rr-9025', 'e10', 'demo-e-9025', NOW()),
  ('demo-rr-9026', 'e10', 'demo-e-9026', NOW()),
  ('demo-rr-9027', 'e12', 'demo-e-9027', NOW()),
  ('demo-rr-9028', 'e12', 'demo-e-9028', NOW()),
  ('demo-rr-9029', 'e12', 'demo-e-9029', NOW()),
  ('demo-rr-9030', 'e12', 'demo-e-9030', NOW()),
  ('demo-rr-9031', 'e12', 'demo-e-9031', NOW()),
  ('demo-rr-9032', 'e12', 'demo-e-9032', NOW()),
  ('demo-rr-9033', 'e12', 'demo-e-9033', NOW()),
  ('demo-rr-9034', 'e14', 'demo-e-9034', NOW()),
  ('demo-rr-9035', 'e14', 'demo-e-9035', NOW()),
  ('demo-rr-9036', 'e14', 'demo-e-9036', NOW()),
  ('demo-rr-9037', 'e14', 'demo-e-9037', NOW()),
  ('demo-rr-9038', 'e14', 'demo-e-9038', NOW()),
  ('demo-rr-9039', 'e14', 'demo-e-9039', NOW()),
  ('demo-rr-9040', 'e14', 'demo-e-9040', NOW()),
  ('demo-rr-9041', 'e17', 'demo-e-9041', NOW()),
  ('demo-rr-9042', 'e17', 'demo-e-9042', NOW()),
  ('demo-rr-9043', 'e17', 'demo-e-9043', NOW()),
  ('demo-rr-9044', 'e17', 'demo-e-9044', NOW()),
  ('demo-rr-9045', 'e17', 'demo-e-9045', NOW()),
  ('demo-rr-9046', 'e17', 'demo-e-9046', NOW()),
  ('demo-rr-9047', 'e19', 'demo-e-9047', NOW()),
  ('demo-rr-9048', 'e19', 'demo-e-9048', NOW()),
  ('demo-rr-9049', 'e19', 'demo-e-9049', NOW()),
  ('demo-rr-9050', 'e19', 'demo-e-9050', NOW()),
  ('demo-rr-9051', 'e19', 'demo-e-9051', NOW()),
  ('demo-rr-9052', 'e19', 'demo-e-9052', NOW()),
  ('demo-rr-9053', 'e19', 'demo-e-9053', NOW()),
  ('demo-rr-9054', 'e21', 'demo-e-9054', NOW()),
  ('demo-rr-9055', 'e21', 'demo-e-9055', NOW()),
  ('demo-rr-9056', 'e21', 'demo-e-9056', NOW()),
  ('demo-rr-9057', 'e21', 'demo-e-9057', NOW()),
  ('demo-rr-9058', 'e21', 'demo-e-9058', NOW()),
  ('demo-rr-9059', 'e21', 'demo-e-9059', NOW()),
  ('demo-rr-9060', 'e21', 'demo-e-9060', NOW()),
  ('demo-rr-9061', 'e21', 'demo-e-9061', NOW()),
  ('demo-rr-9062', 'e23', 'demo-e-9062', NOW()),
  ('demo-rr-9063', 'e23', 'demo-e-9063', NOW()),
  ('demo-rr-9064', 'e23', 'demo-e-9064', NOW()),
  ('demo-rr-9065', 'e23', 'demo-e-9065', NOW()),
  ('demo-rr-9066', 'e23', 'demo-e-9066', NOW()),
  ('demo-rr-9067', 'e23', 'demo-e-9067', NOW()),
  ('demo-rr-9068', 'e23', 'demo-e-9068', NOW()),
  ('demo-rr-9069', 'e25', 'demo-e-9069', NOW()),
  ('demo-rr-9070', 'e25', 'demo-e-9070', NOW()),
  ('demo-rr-9071', 'e25', 'demo-e-9071', NOW()),
  ('demo-rr-9072', 'e25', 'demo-e-9072', NOW()),
  ('demo-rr-9073', 'e25', 'demo-e-9073', NOW()),
  ('demo-rr-9074', 'e25', 'demo-e-9074', NOW()),
  ('demo-rr-9075', 'e25', 'demo-e-9075', NOW()),
  ('demo-rr-9076', 'demo-e-9001', 'demo-e-9076', NOW()),
  ('demo-rr-9077', 'demo-e-9001', 'demo-e-9077', NOW()),
  ('demo-rr-9078', 'demo-e-9001', 'demo-e-9078', NOW()),
  ('demo-rr-9079', 'demo-e-9001', 'demo-e-9079', NOW()),
  ('demo-rr-9080', 'demo-e-9001', 'demo-e-9080', NOW()),
  ('demo-rr-9081', 'demo-e-9001', 'demo-e-9081', NOW()),
  ('demo-rr-9082', 'demo-e-9001', 'demo-e-9082', NOW()),
  ('demo-rr-9083', 'demo-e-9001', 'demo-e-9083', NOW()),
  ('demo-rr-9084', 'demo-e-9002', 'demo-e-9084', NOW()),
  ('demo-rr-9085', 'demo-e-9002', 'demo-e-9085', NOW()),
  ('demo-rr-9086', 'demo-e-9002', 'demo-e-9086', NOW()),
  ('demo-rr-9087', 'demo-e-9002', 'demo-e-9087', NOW()),
  ('demo-rr-9088', 'demo-e-9002', 'demo-e-9088', NOW()),
  ('demo-rr-9089', 'demo-e-9002', 'demo-e-9089', NOW()),
  ('demo-rr-9090', 'demo-e-9002', 'demo-e-9090', NOW()),
  ('demo-rr-9091', 'demo-e-9002', 'demo-e-9091', NOW()),
  ('demo-rr-9092', 'demo-e-9003', 'demo-e-9092', NOW()),
  ('demo-rr-9093', 'demo-e-9003', 'demo-e-9093', NOW()),
  ('demo-rr-9094', 'demo-e-9003', 'demo-e-9094', NOW()),
  ('demo-rr-9095', 'demo-e-9003', 'demo-e-9095', NOW()),
  ('demo-rr-9096', 'demo-e-9003', 'demo-e-9096', NOW()),
  ('demo-rr-9097', 'demo-e-9003', 'demo-e-9097', NOW()),
  ('demo-rr-9098', 'demo-e-9003', 'demo-e-9098', NOW()),
  ('demo-rr-9099', 'demo-e-9004', 'demo-e-9099', NOW()),
  ('demo-rr-9100', 'demo-e-9004', 'demo-e-9100', NOW()),
  ('demo-rr-9101', 'demo-e-9004', 'demo-e-9101', NOW()),
  ('demo-rr-9102', 'demo-e-9004', 'demo-e-9102', NOW()),
  ('demo-rr-9103', 'demo-e-9004', 'demo-e-9103', NOW()),
  ('demo-rr-9104', 'demo-e-9004', 'demo-e-9104', NOW()),
  ('demo-rr-9105', 'demo-e-9004', 'demo-e-9105', NOW()),
  ('demo-rr-9106', 'demo-e-9005', 'demo-e-9106', NOW()),
  ('demo-rr-9107', 'demo-e-9005', 'demo-e-9107', NOW()),
  ('demo-rr-9108', 'demo-e-9005', 'demo-e-9108', NOW()),
  ('demo-rr-9109', 'demo-e-9005', 'demo-e-9109', NOW()),
  ('demo-rr-9110', 'demo-e-9005', 'demo-e-9110', NOW()),
  ('demo-rr-9111', 'demo-e-9005', 'demo-e-9111', NOW()),
  ('demo-rr-9112', 'demo-e-9005', 'demo-e-9112', NOW())
ON DUPLICATE KEY UPDATE superior_id = VALUES(superior_id), subordinate_id = VALUES(subordinate_id);

-- ============================================================
-- ⑤ 角色：全员 employee，新组长另加 manager
-- ============================================================
INSERT INTO sys_user_role (id, user_id, role_id)
SELECT CONCAT('demo-ur-', p.ug, '-e'), p.uid, 'r5' FROM (
  SELECT 'demo-u-9001' AS uid, '9001' AS ug UNION ALL SELECT 'demo-u-9002', '9002' UNION ALL SELECT 'demo-u-9003', '9003' UNION ALL SELECT 'demo-u-9004', '9004' UNION ALL SELECT 'demo-u-9005', '9005' UNION ALL SELECT 'demo-u-9006', '9006' UNION ALL SELECT 'demo-u-9007', '9007' UNION ALL SELECT 'demo-u-9008', '9008' UNION ALL SELECT 'demo-u-9009', '9009' UNION ALL SELECT 'demo-u-9010', '9010' UNION ALL SELECT 'demo-u-9011', '9011' UNION ALL SELECT 'demo-u-9012', '9012' UNION ALL SELECT 'demo-u-9013', '9013' UNION ALL SELECT 'demo-u-9014', '9014' UNION ALL SELECT 'demo-u-9015', '9015' UNION ALL SELECT 'demo-u-9016', '9016' UNION ALL SELECT 'demo-u-9017', '9017' UNION ALL SELECT 'demo-u-9018', '9018' UNION ALL SELECT 'demo-u-9019', '9019' UNION ALL SELECT 'demo-u-9020', '9020' UNION ALL SELECT 'demo-u-9021', '9021' UNION ALL SELECT 'demo-u-9022', '9022' UNION ALL SELECT 'demo-u-9023', '9023' UNION ALL SELECT 'demo-u-9024', '9024' UNION ALL SELECT 'demo-u-9025', '9025' UNION ALL SELECT 'demo-u-9026', '9026' UNION ALL SELECT 'demo-u-9027', '9027' UNION ALL SELECT 'demo-u-9028', '9028' UNION ALL SELECT 'demo-u-9029', '9029' UNION ALL SELECT 'demo-u-9030', '9030' UNION ALL SELECT 'demo-u-9031', '9031' UNION ALL SELECT 'demo-u-9032', '9032' UNION ALL SELECT 'demo-u-9033', '9033' UNION ALL SELECT 'demo-u-9034', '9034' UNION ALL SELECT 'demo-u-9035', '9035' UNION ALL SELECT 'demo-u-9036', '9036' UNION ALL SELECT 'demo-u-9037', '9037' UNION ALL SELECT 'demo-u-9038', '9038' UNION ALL SELECT 'demo-u-9039', '9039' UNION ALL SELECT 'demo-u-9040', '9040' UNION ALL SELECT 'demo-u-9041', '9041' UNION ALL SELECT 'demo-u-9042', '9042' UNION ALL SELECT 'demo-u-9043', '9043' UNION ALL SELECT 'demo-u-9044', '9044' UNION ALL SELECT 'demo-u-9045', '9045' UNION ALL SELECT 'demo-u-9046', '9046' UNION ALL SELECT 'demo-u-9047', '9047' UNION ALL SELECT 'demo-u-9048', '9048' UNION ALL SELECT 'demo-u-9049', '9049' UNION ALL SELECT 'demo-u-9050', '9050' UNION ALL SELECT 'demo-u-9051', '9051' UNION ALL SELECT 'demo-u-9052', '9052' UNION ALL SELECT 'demo-u-9053', '9053' UNION ALL SELECT 'demo-u-9054', '9054' UNION ALL SELECT 'demo-u-9055', '9055' UNION ALL SELECT 'demo-u-9056', '9056' UNION ALL SELECT 'demo-u-9057', '9057' UNION ALL SELECT 'demo-u-9058', '9058' UNION ALL SELECT 'demo-u-9059', '9059' UNION ALL SELECT 'demo-u-9060', '9060' UNION ALL SELECT 'demo-u-9061', '9061' UNION ALL SELECT 'demo-u-9062', '9062' UNION ALL SELECT 'demo-u-9063', '9063' UNION ALL SELECT 'demo-u-9064', '9064' UNION ALL SELECT 'demo-u-9065', '9065' UNION ALL SELECT 'demo-u-9066', '9066' UNION ALL SELECT 'demo-u-9067', '9067' UNION ALL SELECT 'demo-u-9068', '9068' UNION ALL SELECT 'demo-u-9069', '9069' UNION ALL SELECT 'demo-u-9070', '9070' UNION ALL SELECT 'demo-u-9071', '9071' UNION ALL SELECT 'demo-u-9072', '9072' UNION ALL SELECT 'demo-u-9073', '9073' UNION ALL SELECT 'demo-u-9074', '9074' UNION ALL SELECT 'demo-u-9075', '9075' UNION ALL SELECT 'demo-u-9076', '9076' UNION ALL SELECT 'demo-u-9077', '9077' UNION ALL SELECT 'demo-u-9078', '9078' UNION ALL SELECT 'demo-u-9079', '9079' UNION ALL SELECT 'demo-u-9080', '9080' UNION ALL SELECT 'demo-u-9081', '9081' UNION ALL SELECT 'demo-u-9082', '9082' UNION ALL SELECT 'demo-u-9083', '9083' UNION ALL SELECT 'demo-u-9084', '9084' UNION ALL SELECT 'demo-u-9085', '9085' UNION ALL SELECT 'demo-u-9086', '9086' UNION ALL SELECT 'demo-u-9087', '9087' UNION ALL SELECT 'demo-u-9088', '9088' UNION ALL SELECT 'demo-u-9089', '9089' UNION ALL SELECT 'demo-u-9090', '9090' UNION ALL SELECT 'demo-u-9091', '9091' UNION ALL SELECT 'demo-u-9092', '9092' UNION ALL SELECT 'demo-u-9093', '9093' UNION ALL SELECT 'demo-u-9094', '9094' UNION ALL SELECT 'demo-u-9095', '9095' UNION ALL SELECT 'demo-u-9096', '9096' UNION ALL SELECT 'demo-u-9097', '9097' UNION ALL SELECT 'demo-u-9098', '9098' UNION ALL SELECT 'demo-u-9099', '9099' UNION ALL SELECT 'demo-u-9100', '9100' UNION ALL SELECT 'demo-u-9101', '9101' UNION ALL SELECT 'demo-u-9102', '9102' UNION ALL SELECT 'demo-u-9103', '9103' UNION ALL SELECT 'demo-u-9104', '9104' UNION ALL SELECT 'demo-u-9105', '9105' UNION ALL SELECT 'demo-u-9106', '9106' UNION ALL SELECT 'demo-u-9107', '9107' UNION ALL SELECT 'demo-u-9108', '9108' UNION ALL SELECT 'demo-u-9109', '9109' UNION ALL SELECT 'demo-u-9110', '9110' UNION ALL SELECT 'demo-u-9111', '9111' UNION ALL SELECT 'demo-u-9112', '9112'
) p
ON DUPLICATE KEY UPDATE id = VALUES(id);

INSERT INTO sys_user_role (id, user_id, role_id)
SELECT CONCAT('demo-ur-', p.ug, '-m'), p.uid, 'r4' FROM (
  SELECT 'demo-u-9001' AS uid, '9001' AS ug UNION ALL SELECT 'demo-u-9002', '9002' UNION ALL SELECT 'demo-u-9003', '9003' UNION ALL SELECT 'demo-u-9004', '9004' UNION ALL SELECT 'demo-u-9005', '9005'
) p
ON DUPLICATE KEY UPDATE id = VALUES(id);

-- ============================================================
-- ⑥ 请假 120 条：60% 通过 / 25% 待审批 / 15% 驳回，起始日近 90 天内
--    待审批的申请人都在组长/部门负责人之下，保证有人可审（汇报关系见 ④）
-- ============================================================
INSERT INTO leave_request (id, employee_id, department_id, leave_type, start_date, end_date,
                           duration_days, reason, status, approver_id, approve_time,
                           approve_comment, created_at, updated_at)
VALUES
  ('demo-leave-0001', 'demo-e-9001', 'd18', 'annual', DATE_SUB(CURDATE(), INTERVAL 1 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 1 DAY), INTERVAL 0 DAY), 1.0, '家中有事处理', 'approved', 'e9', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 2 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 3 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 3 DAY), '10:00:00')),
  ('demo-leave-0002', 'demo-e-9002', 'd19', 'sick', DATE_SUB(CURDATE(), INTERVAL 8 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 8 DAY), INTERVAL 3 DAY), 4.0, '身体不适就医', 'approved', 'e16', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 9 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 10 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 10 DAY), '10:00:00')),
  ('demo-leave-0003', 'demo-e-9003', 'd20', 'personal', DATE_SUB(CURDATE(), INTERVAL 15 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 15 DAY), INTERVAL 6 DAY), 7.0, '年假出行', 'approved', 'e27', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 16 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 17 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 17 DAY), '10:00:00')),
  ('demo-leave-0004', 'demo-e-9004', 'd21', 'marriage', DATE_SUB(CURDATE(), INTERVAL 22 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 22 DAY), INTERVAL 9 DAY), 10.0, '子女学校活动', 'approved', 'e27', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 23 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 24 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 24 DAY), '10:00:00')),
  ('demo-leave-0005', 'demo-e-9005', 'd22', 'annual', DATE_SUB(CURDATE(), INTERVAL 29 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 29 DAY), INTERVAL 2 DAY), 3.0, '办理个人证件', 'approved', 'e27', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 30 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 31 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 31 DAY), '10:00:00')),
  ('demo-leave-0006', 'demo-e-9006', 'd4', 'sick', DATE_SUB(CURDATE(), INTERVAL 36 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 36 DAY), INTERVAL 5 DAY), 6.0, '回乡探亲', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 37 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 38 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 38 DAY), '10:00:00')),
  ('demo-leave-0007', 'demo-e-9007', 'd4', 'personal', DATE_SUB(CURDATE(), INTERVAL 43 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 43 DAY), INTERVAL 8 DAY), 9.0, '陪同家人复查', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 44 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 45 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 45 DAY), '10:00:00')),
  ('demo-leave-0008', 'demo-e-9008', 'd4', 'marriage', DATE_SUB(CURDATE(), INTERVAL 50 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 50 DAY), INTERVAL 1 DAY), 2.0, '家中有事处理', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 51 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 52 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 52 DAY), '10:00:00')),
  ('demo-leave-0009', 'demo-e-9009', 'd4', 'annual', DATE_SUB(CURDATE(), INTERVAL 57 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 57 DAY), INTERVAL 4 DAY), 5.0, '身体不适就医', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 58 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 59 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 59 DAY), '10:00:00')),
  ('demo-leave-0010', 'demo-e-9010', 'd4', 'sick', DATE_SUB(CURDATE(), INTERVAL 64 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 64 DAY), INTERVAL 7 DAY), 8.0, '年假出行', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 65 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 66 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 66 DAY), '10:00:00')),
  ('demo-leave-0011', 'demo-e-9011', 'd4', 'personal', DATE_SUB(CURDATE(), INTERVAL 71 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 71 DAY), INTERVAL 0 DAY), 1.0, '子女学校活动', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 72 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 73 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 73 DAY), '10:00:00')),
  ('demo-leave-0012', 'demo-e-9012', 'd4', 'marriage', DATE_SUB(CURDATE(), INTERVAL 78 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 78 DAY), INTERVAL 3 DAY), 4.0, '办理个人证件', 'approved', 'e5', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 79 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 80 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 80 DAY), '10:00:00')),
  ('demo-leave-0013', 'demo-e-9013', 'd5', 'annual', DATE_SUB(CURDATE(), INTERVAL 85 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 85 DAY), INTERVAL 6 DAY), 7.0, '回乡探亲', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 87 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 87 DAY), '10:00:00')),
  ('demo-leave-0014', 'demo-e-9014', 'd5', 'sick', DATE_SUB(CURDATE(), INTERVAL 4 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 4 DAY), INTERVAL 9 DAY), 10.0, '陪同家人复查', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 6 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 6 DAY), '10:00:00')),
  ('demo-leave-0015', 'demo-e-9015', 'd5', 'personal', DATE_SUB(CURDATE(), INTERVAL 11 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 11 DAY), INTERVAL 2 DAY), 3.0, '家中有事处理', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 13 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 13 DAY), '10:00:00')),
  ('demo-leave-0016', 'demo-e-9016', 'd5', 'marriage', DATE_SUB(CURDATE(), INTERVAL 18 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 18 DAY), INTERVAL 5 DAY), 6.0, '身体不适就医', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '10:00:00')),
  ('demo-leave-0017', 'demo-e-9017', 'd5', 'annual', DATE_SUB(CURDATE(), INTERVAL 25 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 25 DAY), INTERVAL 8 DAY), 9.0, '年假出行', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 27 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 27 DAY), '10:00:00')),
  ('demo-leave-0018', 'demo-e-9018', 'd5', 'sick', DATE_SUB(CURDATE(), INTERVAL 32 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 32 DAY), INTERVAL 1 DAY), 2.0, '子女学校活动', 'rejected', 'e7', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 33 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 34 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 34 DAY), '10:00:00')),
  ('demo-leave-0019', 'demo-e-9019', 'd5', 'personal', DATE_SUB(CURDATE(), INTERVAL 39 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 39 DAY), INTERVAL 4 DAY), 5.0, '办理个人证件', 'rejected', 'e7', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 40 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 41 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 41 DAY), '10:00:00')),
  ('demo-leave-0020', 'demo-e-9020', 'd7', 'marriage', DATE_SUB(CURDATE(), INTERVAL 46 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 46 DAY), INTERVAL 7 DAY), 8.0, '回乡探亲', 'rejected', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 47 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 48 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 48 DAY), '10:00:00')),
  ('demo-leave-0021', 'demo-e-9021', 'd7', 'annual', DATE_SUB(CURDATE(), INTERVAL 53 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 53 DAY), INTERVAL 0 DAY), 1.0, '陪同家人复查', 'approved', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 54 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 55 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 55 DAY), '10:00:00')),
  ('demo-leave-0022', 'demo-e-9022', 'd7', 'sick', DATE_SUB(CURDATE(), INTERVAL 60 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 60 DAY), INTERVAL 3 DAY), 4.0, '家中有事处理', 'approved', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 61 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 62 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 62 DAY), '10:00:00')),
  ('demo-leave-0023', 'demo-e-9023', 'd7', 'personal', DATE_SUB(CURDATE(), INTERVAL 67 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 67 DAY), INTERVAL 6 DAY), 7.0, '身体不适就医', 'approved', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 68 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 69 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 69 DAY), '10:00:00')),
  ('demo-leave-0024', 'demo-e-9024', 'd7', 'marriage', DATE_SUB(CURDATE(), INTERVAL 74 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 74 DAY), INTERVAL 9 DAY), 10.0, '年假出行', 'approved', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 75 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 76 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 76 DAY), '10:00:00')),
  ('demo-leave-0025', 'demo-e-9025', 'd7', 'annual', DATE_SUB(CURDATE(), INTERVAL 81 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 81 DAY), INTERVAL 2 DAY), 3.0, '子女学校活动', 'approved', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 82 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 83 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 83 DAY), '10:00:00')),
  ('demo-leave-0026', 'demo-e-9026', 'd7', 'sick', DATE_SUB(CURDATE(), INTERVAL 88 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 88 DAY), INTERVAL 5 DAY), 6.0, '办理个人证件', 'approved', 'e10', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 89 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 90 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 90 DAY), '10:00:00')),
  ('demo-leave-0027', 'demo-e-9027', 'd8', 'personal', DATE_SUB(CURDATE(), INTERVAL 7 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 7 DAY), INTERVAL 8 DAY), 9.0, '回乡探亲', 'approved', 'e12', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 8 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 9 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 9 DAY), '10:00:00')),
  ('demo-leave-0028', 'demo-e-9028', 'd8', 'marriage', DATE_SUB(CURDATE(), INTERVAL 14 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 14 DAY), INTERVAL 1 DAY), 2.0, '陪同家人复查', 'approved', 'e12', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 15 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 16 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 16 DAY), '10:00:00')),
  ('demo-leave-0029', 'demo-e-9029', 'd8', 'annual', DATE_SUB(CURDATE(), INTERVAL 21 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 21 DAY), INTERVAL 4 DAY), 5.0, '家中有事处理', 'approved', 'e12', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 22 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 23 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 23 DAY), '10:00:00')),
  ('demo-leave-0030', 'demo-e-9030', 'd8', 'sick', DATE_SUB(CURDATE(), INTERVAL 28 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 28 DAY), INTERVAL 7 DAY), 8.0, '身体不适就医', 'approved', 'e12', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 29 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 30 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 30 DAY), '10:00:00')),
  ('demo-leave-0031', 'demo-e-9031', 'd8', 'personal', DATE_SUB(CURDATE(), INTERVAL 35 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 35 DAY), INTERVAL 0 DAY), 1.0, '年假出行', 'approved', 'e12', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 36 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 37 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 37 DAY), '10:00:00')),
  ('demo-leave-0032', 'demo-e-9032', 'd8', 'marriage', DATE_SUB(CURDATE(), INTERVAL 42 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 42 DAY), INTERVAL 3 DAY), 4.0, '子女学校活动', 'approved', 'e12', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 43 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 44 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 44 DAY), '10:00:00')),
  ('demo-leave-0033', 'demo-e-9033', 'd8', 'annual', DATE_SUB(CURDATE(), INTERVAL 49 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 49 DAY), INTERVAL 6 DAY), 7.0, '办理个人证件', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 51 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 51 DAY), '10:00:00')),
  ('demo-leave-0034', 'demo-e-9034', 'd9', 'sick', DATE_SUB(CURDATE(), INTERVAL 56 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 56 DAY), INTERVAL 9 DAY), 10.0, '回乡探亲', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 58 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 58 DAY), '10:00:00')),
  ('demo-leave-0035', 'demo-e-9035', 'd9', 'personal', DATE_SUB(CURDATE(), INTERVAL 63 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 63 DAY), INTERVAL 2 DAY), 3.0, '陪同家人复查', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 65 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 65 DAY), '10:00:00')),
  ('demo-leave-0036', 'demo-e-9036', 'd9', 'marriage', DATE_SUB(CURDATE(), INTERVAL 70 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 70 DAY), INTERVAL 5 DAY), 6.0, '家中有事处理', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 72 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 72 DAY), '10:00:00')),
  ('demo-leave-0037', 'demo-e-9037', 'd9', 'annual', DATE_SUB(CURDATE(), INTERVAL 77 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 77 DAY), INTERVAL 8 DAY), 9.0, '身体不适就医', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 79 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 79 DAY), '10:00:00')),
  ('demo-leave-0038', 'demo-e-9038', 'd9', 'sick', DATE_SUB(CURDATE(), INTERVAL 84 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 84 DAY), INTERVAL 1 DAY), 2.0, '年假出行', 'rejected', 'e14', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 85 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 86 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 86 DAY), '10:00:00')),
  ('demo-leave-0039', 'demo-e-9039', 'd9', 'personal', DATE_SUB(CURDATE(), INTERVAL 3 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 3 DAY), INTERVAL 4 DAY), 5.0, '子女学校活动', 'rejected', 'e14', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 4 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 5 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 5 DAY), '10:00:00')),
  ('demo-leave-0040', 'demo-e-9040', 'd9', 'marriage', DATE_SUB(CURDATE(), INTERVAL 10 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 10 DAY), INTERVAL 7 DAY), 8.0, '办理个人证件', 'rejected', 'e14', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 11 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 12 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 12 DAY), '10:00:00')),
  ('demo-leave-0041', 'demo-e-9041', 'd11', 'annual', DATE_SUB(CURDATE(), INTERVAL 17 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 17 DAY), INTERVAL 0 DAY), 1.0, '回乡探亲', 'approved', 'e17', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 18 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 19 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 19 DAY), '10:00:00')),
  ('demo-leave-0042', 'demo-e-9042', 'd11', 'sick', DATE_SUB(CURDATE(), INTERVAL 24 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 24 DAY), INTERVAL 3 DAY), 4.0, '陪同家人复查', 'approved', 'e17', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 25 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 26 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 26 DAY), '10:00:00')),
  ('demo-leave-0043', 'demo-e-9043', 'd11', 'personal', DATE_SUB(CURDATE(), INTERVAL 31 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 31 DAY), INTERVAL 6 DAY), 7.0, '家中有事处理', 'approved', 'e17', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 32 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 33 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 33 DAY), '10:00:00')),
  ('demo-leave-0044', 'demo-e-9044', 'd11', 'marriage', DATE_SUB(CURDATE(), INTERVAL 38 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 38 DAY), INTERVAL 9 DAY), 10.0, '身体不适就医', 'approved', 'e17', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 39 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 40 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 40 DAY), '10:00:00')),
  ('demo-leave-0045', 'demo-e-9045', 'd11', 'annual', DATE_SUB(CURDATE(), INTERVAL 45 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 45 DAY), INTERVAL 2 DAY), 3.0, '年假出行', 'approved', 'e17', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 46 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 47 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 47 DAY), '10:00:00')),
  ('demo-leave-0046', 'demo-e-9046', 'd11', 'sick', DATE_SUB(CURDATE(), INTERVAL 52 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 52 DAY), INTERVAL 5 DAY), 6.0, '子女学校活动', 'approved', 'e17', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 53 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 54 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 54 DAY), '10:00:00')),
  ('demo-leave-0047', 'demo-e-9047', 'd12', 'personal', DATE_SUB(CURDATE(), INTERVAL 59 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 59 DAY), INTERVAL 8 DAY), 9.0, '办理个人证件', 'approved', 'e19', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 60 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 61 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 61 DAY), '10:00:00')),
  ('demo-leave-0048', 'demo-e-9048', 'd12', 'marriage', DATE_SUB(CURDATE(), INTERVAL 66 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 66 DAY), INTERVAL 1 DAY), 2.0, '回乡探亲', 'approved', 'e19', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 67 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 68 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 68 DAY), '10:00:00')),
  ('demo-leave-0049', 'demo-e-9049', 'd12', 'annual', DATE_SUB(CURDATE(), INTERVAL 73 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 73 DAY), INTERVAL 4 DAY), 5.0, '陪同家人复查', 'approved', 'e19', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 74 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 75 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 75 DAY), '10:00:00')),
  ('demo-leave-0050', 'demo-e-9050', 'd12', 'sick', DATE_SUB(CURDATE(), INTERVAL 80 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 80 DAY), INTERVAL 7 DAY), 8.0, '家中有事处理', 'approved', 'e19', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 81 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 82 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 82 DAY), '10:00:00')),
  ('demo-leave-0051', 'demo-e-9051', 'd12', 'personal', DATE_SUB(CURDATE(), INTERVAL 87 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 87 DAY), INTERVAL 0 DAY), 1.0, '身体不适就医', 'approved', 'e19', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 88 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 89 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 89 DAY), '10:00:00')),
  ('demo-leave-0052', 'demo-e-9052', 'd12', 'marriage', DATE_SUB(CURDATE(), INTERVAL 6 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 6 DAY), INTERVAL 3 DAY), 4.0, '年假出行', 'approved', 'e19', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 7 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 8 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 8 DAY), '10:00:00')),
  ('demo-leave-0053', 'demo-e-9053', 'd12', 'annual', DATE_SUB(CURDATE(), INTERVAL 13 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 13 DAY), INTERVAL 6 DAY), 7.0, '子女学校活动', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 15 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 15 DAY), '10:00:00')),
  ('demo-leave-0054', 'demo-e-9054', 'd13', 'sick', DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 20 DAY), INTERVAL 9 DAY), 10.0, '办理个人证件', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 22 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 22 DAY), '10:00:00')),
  ('demo-leave-0055', 'demo-e-9055', 'd13', 'personal', DATE_SUB(CURDATE(), INTERVAL 27 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 27 DAY), INTERVAL 2 DAY), 3.0, '回乡探亲', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 29 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 29 DAY), '10:00:00')),
  ('demo-leave-0056', 'demo-e-9056', 'd13', 'marriage', DATE_SUB(CURDATE(), INTERVAL 34 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 34 DAY), INTERVAL 5 DAY), 6.0, '陪同家人复查', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 36 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 36 DAY), '10:00:00')),
  ('demo-leave-0057', 'demo-e-9057', 'd13', 'annual', DATE_SUB(CURDATE(), INTERVAL 41 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 41 DAY), INTERVAL 8 DAY), 9.0, '家中有事处理', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 43 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 43 DAY), '10:00:00')),
  ('demo-leave-0058', 'demo-e-9058', 'd13', 'sick', DATE_SUB(CURDATE(), INTERVAL 48 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 48 DAY), INTERVAL 1 DAY), 2.0, '身体不适就医', 'rejected', 'e21', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 49 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 50 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 50 DAY), '10:00:00')),
  ('demo-leave-0059', 'demo-e-9059', 'd13', 'personal', DATE_SUB(CURDATE(), INTERVAL 55 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 55 DAY), INTERVAL 4 DAY), 5.0, '年假出行', 'rejected', 'e21', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 56 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 57 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 57 DAY), '10:00:00')),
  ('demo-leave-0060', 'demo-e-9060', 'd13', 'marriage', DATE_SUB(CURDATE(), INTERVAL 62 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 62 DAY), INTERVAL 7 DAY), 8.0, '子女学校活动', 'rejected', 'e21', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 63 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 64 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 64 DAY), '10:00:00')),
  ('demo-leave-0061', 'demo-e-9061', 'd13', 'annual', DATE_SUB(CURDATE(), INTERVAL 69 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 69 DAY), INTERVAL 0 DAY), 1.0, '办理个人证件', 'approved', 'e21', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 70 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 71 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 71 DAY), '10:00:00')),
  ('demo-leave-0062', 'demo-e-9062', 'd15', 'sick', DATE_SUB(CURDATE(), INTERVAL 76 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 76 DAY), INTERVAL 3 DAY), 4.0, '回乡探亲', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 77 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 78 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 78 DAY), '10:00:00')),
  ('demo-leave-0063', 'demo-e-9063', 'd15', 'personal', DATE_SUB(CURDATE(), INTERVAL 83 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 83 DAY), INTERVAL 6 DAY), 7.0, '陪同家人复查', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 84 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 85 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 85 DAY), '10:00:00')),
  ('demo-leave-0064', 'demo-e-9064', 'd15', 'marriage', DATE_SUB(CURDATE(), INTERVAL 2 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 2 DAY), INTERVAL 9 DAY), 10.0, '家中有事处理', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 3 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 4 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 4 DAY), '10:00:00')),
  ('demo-leave-0065', 'demo-e-9065', 'd15', 'annual', DATE_SUB(CURDATE(), INTERVAL 9 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 9 DAY), INTERVAL 2 DAY), 3.0, '身体不适就医', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 10 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 11 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 11 DAY), '10:00:00')),
  ('demo-leave-0066', 'demo-e-9066', 'd15', 'sick', DATE_SUB(CURDATE(), INTERVAL 16 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 16 DAY), INTERVAL 5 DAY), 6.0, '年假出行', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 17 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 18 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 18 DAY), '10:00:00')),
  ('demo-leave-0067', 'demo-e-9067', 'd15', 'personal', DATE_SUB(CURDATE(), INTERVAL 23 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 23 DAY), INTERVAL 8 DAY), 9.0, '子女学校活动', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 24 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 25 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 25 DAY), '10:00:00')),
  ('demo-leave-0068', 'demo-e-9068', 'd15', 'marriage', DATE_SUB(CURDATE(), INTERVAL 30 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 30 DAY), INTERVAL 1 DAY), 2.0, '办理个人证件', 'approved', 'e23', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 31 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 32 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 32 DAY), '10:00:00')),
  ('demo-leave-0069', 'demo-e-9069', 'd16', 'annual', DATE_SUB(CURDATE(), INTERVAL 37 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 37 DAY), INTERVAL 4 DAY), 5.0, '回乡探亲', 'approved', 'e25', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 38 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 39 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 39 DAY), '10:00:00')),
  ('demo-leave-0070', 'demo-e-9070', 'd16', 'sick', DATE_SUB(CURDATE(), INTERVAL 44 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 44 DAY), INTERVAL 7 DAY), 8.0, '陪同家人复查', 'approved', 'e25', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 45 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 46 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 46 DAY), '10:00:00')),
  ('demo-leave-0071', 'demo-e-9071', 'd16', 'personal', DATE_SUB(CURDATE(), INTERVAL 51 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 51 DAY), INTERVAL 0 DAY), 1.0, '家中有事处理', 'approved', 'e25', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 52 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 53 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 53 DAY), '10:00:00')),
  ('demo-leave-0072', 'demo-e-9072', 'd16', 'marriage', DATE_SUB(CURDATE(), INTERVAL 58 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 58 DAY), INTERVAL 3 DAY), 4.0, '身体不适就医', 'approved', 'e25', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 59 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 60 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 60 DAY), '10:00:00')),
  ('demo-leave-0073', 'demo-e-9073', 'd16', 'annual', DATE_SUB(CURDATE(), INTERVAL 65 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 65 DAY), INTERVAL 6 DAY), 7.0, '年假出行', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 67 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 67 DAY), '10:00:00')),
  ('demo-leave-0074', 'demo-e-9074', 'd16', 'sick', DATE_SUB(CURDATE(), INTERVAL 72 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 72 DAY), INTERVAL 9 DAY), 10.0, '子女学校活动', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 74 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 74 DAY), '10:00:00')),
  ('demo-leave-0075', 'demo-e-9075', 'd16', 'personal', DATE_SUB(CURDATE(), INTERVAL 79 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 79 DAY), INTERVAL 2 DAY), 3.0, '办理个人证件', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 81 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 81 DAY), '10:00:00')),
  ('demo-leave-0076', 'demo-e-9076', 'd18', 'marriage', DATE_SUB(CURDATE(), INTERVAL 86 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 86 DAY), INTERVAL 5 DAY), 6.0, '回乡探亲', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 88 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 88 DAY), '10:00:00')),
  ('demo-leave-0077', 'demo-e-9077', 'd18', 'annual', DATE_SUB(CURDATE(), INTERVAL 5 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 5 DAY), INTERVAL 8 DAY), 9.0, '陪同家人复查', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 7 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 7 DAY), '10:00:00')),
  ('demo-leave-0078', 'demo-e-9078', 'd18', 'sick', DATE_SUB(CURDATE(), INTERVAL 12 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 12 DAY), INTERVAL 1 DAY), 2.0, '家中有事处理', 'rejected', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 13 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 14 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 14 DAY), '10:00:00')),
  ('demo-leave-0079', 'demo-e-9079', 'd18', 'personal', DATE_SUB(CURDATE(), INTERVAL 19 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 19 DAY), INTERVAL 4 DAY), 5.0, '身体不适就医', 'rejected', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 21 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 21 DAY), '10:00:00')),
  ('demo-leave-0080', 'demo-e-9080', 'd18', 'marriage', DATE_SUB(CURDATE(), INTERVAL 26 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 26 DAY), INTERVAL 7 DAY), 8.0, '年假出行', 'rejected', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 27 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 28 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 28 DAY), '10:00:00')),
  ('demo-leave-0081', 'demo-e-9081', 'd18', 'annual', DATE_SUB(CURDATE(), INTERVAL 33 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 33 DAY), INTERVAL 0 DAY), 1.0, '子女学校活动', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 34 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 35 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 35 DAY), '10:00:00')),
  ('demo-leave-0082', 'demo-e-9082', 'd18', 'sick', DATE_SUB(CURDATE(), INTERVAL 40 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 40 DAY), INTERVAL 3 DAY), 4.0, '办理个人证件', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 41 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 42 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 42 DAY), '10:00:00')),
  ('demo-leave-0083', 'demo-e-9083', 'd18', 'personal', DATE_SUB(CURDATE(), INTERVAL 47 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 47 DAY), INTERVAL 6 DAY), 7.0, '回乡探亲', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 48 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 49 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 49 DAY), '10:00:00')),
  ('demo-leave-0084', 'demo-e-9084', 'd19', 'marriage', DATE_SUB(CURDATE(), INTERVAL 54 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 54 DAY), INTERVAL 9 DAY), 10.0, '陪同家人复查', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 55 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 56 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 56 DAY), '10:00:00')),
  ('demo-leave-0085', 'demo-e-9085', 'd19', 'annual', DATE_SUB(CURDATE(), INTERVAL 61 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 61 DAY), INTERVAL 2 DAY), 3.0, '家中有事处理', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 62 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 63 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 63 DAY), '10:00:00')),
  ('demo-leave-0086', 'demo-e-9086', 'd19', 'sick', DATE_SUB(CURDATE(), INTERVAL 68 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 68 DAY), INTERVAL 5 DAY), 6.0, '身体不适就医', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 69 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 70 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 70 DAY), '10:00:00')),
  ('demo-leave-0087', 'demo-e-9087', 'd19', 'personal', DATE_SUB(CURDATE(), INTERVAL 75 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 75 DAY), INTERVAL 8 DAY), 9.0, '年假出行', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 76 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 77 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 77 DAY), '10:00:00')),
  ('demo-leave-0088', 'demo-e-9088', 'd19', 'marriage', DATE_SUB(CURDATE(), INTERVAL 82 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 82 DAY), INTERVAL 1 DAY), 2.0, '子女学校活动', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 83 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 84 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 84 DAY), '10:00:00')),
  ('demo-leave-0089', 'demo-e-9089', 'd19', 'annual', DATE_SUB(CURDATE(), INTERVAL 1 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 1 DAY), INTERVAL 4 DAY), 5.0, '办理个人证件', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 2 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 3 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 3 DAY), '10:00:00')),
  ('demo-leave-0090', 'demo-e-9090', 'd19', 'sick', DATE_SUB(CURDATE(), INTERVAL 8 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 8 DAY), INTERVAL 7 DAY), 8.0, '回乡探亲', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 9 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 10 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 10 DAY), '10:00:00')),
  ('demo-leave-0091', 'demo-e-9091', 'd19', 'personal', DATE_SUB(CURDATE(), INTERVAL 15 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 15 DAY), INTERVAL 0 DAY), 1.0, '陪同家人复查', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 16 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 17 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 17 DAY), '10:00:00')),
  ('demo-leave-0092', 'demo-e-9092', 'd20', 'marriage', DATE_SUB(CURDATE(), INTERVAL 22 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 22 DAY), INTERVAL 3 DAY), 4.0, '家中有事处理', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 23 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 24 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 24 DAY), '10:00:00')),
  ('demo-leave-0093', 'demo-e-9093', 'd20', 'annual', DATE_SUB(CURDATE(), INTERVAL 29 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 29 DAY), INTERVAL 6 DAY), 7.0, '身体不适就医', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 31 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 31 DAY), '10:00:00')),
  ('demo-leave-0094', 'demo-e-9094', 'd20', 'sick', DATE_SUB(CURDATE(), INTERVAL 36 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 36 DAY), INTERVAL 9 DAY), 10.0, '年假出行', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 38 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 38 DAY), '10:00:00')),
  ('demo-leave-0095', 'demo-e-9095', 'd20', 'personal', DATE_SUB(CURDATE(), INTERVAL 43 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 43 DAY), INTERVAL 2 DAY), 3.0, '子女学校活动', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 45 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 45 DAY), '10:00:00')),
  ('demo-leave-0096', 'demo-e-9096', 'd20', 'marriage', DATE_SUB(CURDATE(), INTERVAL 50 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 50 DAY), INTERVAL 5 DAY), 6.0, '办理个人证件', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 52 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 52 DAY), '10:00:00')),
  ('demo-leave-0097', 'demo-e-9097', 'd20', 'annual', DATE_SUB(CURDATE(), INTERVAL 57 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 57 DAY), INTERVAL 8 DAY), 9.0, '回乡探亲', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 59 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 59 DAY), '10:00:00')),
  ('demo-leave-0098', 'demo-e-9098', 'd20', 'sick', DATE_SUB(CURDATE(), INTERVAL 64 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 64 DAY), INTERVAL 1 DAY), 2.0, '陪同家人复查', 'rejected', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 65 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 66 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 66 DAY), '10:00:00')),
  ('demo-leave-0099', 'demo-e-9099', 'd21', 'personal', DATE_SUB(CURDATE(), INTERVAL 71 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 71 DAY), INTERVAL 4 DAY), 5.0, '家中有事处理', 'rejected', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 72 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 73 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 73 DAY), '10:00:00')),
  ('demo-leave-0100', 'demo-e-9100', 'd21', 'marriage', DATE_SUB(CURDATE(), INTERVAL 78 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 78 DAY), INTERVAL 7 DAY), 8.0, '身体不适就医', 'rejected', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 79 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 80 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 80 DAY), '10:00:00')),
  ('demo-leave-0101', 'demo-e-9101', 'd21', 'annual', DATE_SUB(CURDATE(), INTERVAL 85 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 85 DAY), INTERVAL 0 DAY), 1.0, '年假出行', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 86 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 87 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 87 DAY), '10:00:00')),
  ('demo-leave-0102', 'demo-e-9102', 'd21', 'sick', DATE_SUB(CURDATE(), INTERVAL 4 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 4 DAY), INTERVAL 3 DAY), 4.0, '子女学校活动', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 5 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 6 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 6 DAY), '10:00:00')),
  ('demo-leave-0103', 'demo-e-9103', 'd21', 'personal', DATE_SUB(CURDATE(), INTERVAL 11 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 11 DAY), INTERVAL 6 DAY), 7.0, '办理个人证件', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 12 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 13 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 13 DAY), '10:00:00')),
  ('demo-leave-0104', 'demo-e-9104', 'd21', 'marriage', DATE_SUB(CURDATE(), INTERVAL 18 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 18 DAY), INTERVAL 9 DAY), 10.0, '回乡探亲', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 19 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 20 DAY), '10:00:00')),
  ('demo-leave-0105', 'demo-e-9105', 'd21', 'annual', DATE_SUB(CURDATE(), INTERVAL 25 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 25 DAY), INTERVAL 2 DAY), 3.0, '陪同家人复查', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 26 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 27 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 27 DAY), '10:00:00')),
  ('demo-leave-0106', 'demo-e-9106', 'd22', 'sick', DATE_SUB(CURDATE(), INTERVAL 32 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 32 DAY), INTERVAL 5 DAY), 6.0, '家中有事处理', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 33 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 34 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 34 DAY), '10:00:00')),
  ('demo-leave-0107', 'demo-e-9107', 'd22', 'personal', DATE_SUB(CURDATE(), INTERVAL 39 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 39 DAY), INTERVAL 8 DAY), 9.0, '身体不适就医', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 40 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 41 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 41 DAY), '10:00:00')),
  ('demo-leave-0108', 'demo-e-9108', 'd22', 'marriage', DATE_SUB(CURDATE(), INTERVAL 46 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 46 DAY), INTERVAL 1 DAY), 2.0, '年假出行', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 47 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 48 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 48 DAY), '10:00:00')),
  ('demo-leave-0109', 'demo-e-9109', 'd22', 'annual', DATE_SUB(CURDATE(), INTERVAL 53 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 53 DAY), INTERVAL 4 DAY), 5.0, '子女学校活动', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 54 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 55 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 55 DAY), '10:00:00')),
  ('demo-leave-0110', 'demo-e-9110', 'd22', 'sick', DATE_SUB(CURDATE(), INTERVAL 60 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 60 DAY), INTERVAL 7 DAY), 8.0, '办理个人证件', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 61 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 62 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 62 DAY), '10:00:00')),
  ('demo-leave-0111', 'demo-e-9111', 'd22', 'personal', DATE_SUB(CURDATE(), INTERVAL 67 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 67 DAY), INTERVAL 0 DAY), 1.0, '回乡探亲', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 68 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 69 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 69 DAY), '10:00:00')),
  ('demo-leave-0112', 'demo-e-9112', 'd22', 'marriage', DATE_SUB(CURDATE(), INTERVAL 74 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 74 DAY), INTERVAL 3 DAY), 4.0, '陪同家人复查', 'approved', 'None', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 75 DAY), '16:20:00'), '同意', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 76 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 76 DAY), '10:00:00')),
  ('demo-leave-0113', 'demo-e-9011', 'd4', 'annual', DATE_SUB(CURDATE(), INTERVAL 81 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 81 DAY), INTERVAL 6 DAY), 7.0, '家中有事处理', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 83 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 83 DAY), '10:00:00')),
  ('demo-leave-0114', 'demo-e-9012', 'd4', 'sick', DATE_SUB(CURDATE(), INTERVAL 88 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 88 DAY), INTERVAL 9 DAY), 10.0, '身体不适就医', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 90 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 90 DAY), '10:00:00')),
  ('demo-leave-0115', 'demo-e-9013', 'd5', 'personal', DATE_SUB(CURDATE(), INTERVAL 7 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 7 DAY), INTERVAL 2 DAY), 3.0, '年假出行', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 9 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 9 DAY), '10:00:00')),
  ('demo-leave-0116', 'demo-e-9014', 'd5', 'marriage', DATE_SUB(CURDATE(), INTERVAL 14 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 14 DAY), INTERVAL 5 DAY), 6.0, '子女学校活动', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 16 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 16 DAY), '10:00:00')),
  ('demo-leave-0117', 'demo-e-9015', 'd5', 'annual', DATE_SUB(CURDATE(), INTERVAL 21 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 21 DAY), INTERVAL 8 DAY), 9.0, '办理个人证件', 'pending', NULL, NULL, NULL, TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 23 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 23 DAY), '10:00:00')),
  ('demo-leave-0118', 'demo-e-9016', 'd5', 'sick', DATE_SUB(CURDATE(), INTERVAL 28 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 28 DAY), INTERVAL 1 DAY), 2.0, '回乡探亲', 'rejected', 'e7', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 29 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 30 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 30 DAY), '10:00:00')),
  ('demo-leave-0119', 'demo-e-9017', 'd5', 'personal', DATE_SUB(CURDATE(), INTERVAL 35 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 35 DAY), INTERVAL 4 DAY), 5.0, '陪同家人复查', 'rejected', 'e7', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 36 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 37 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 37 DAY), '10:00:00')),
  ('demo-leave-0120', 'demo-e-9018', 'd5', 'marriage', DATE_SUB(CURDATE(), INTERVAL 42 DAY), DATE_ADD(DATE_SUB(CURDATE(), INTERVAL 42 DAY), INTERVAL 7 DAY), 8.0, '家中有事处理', 'rejected', 'e7', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 43 DAY), '16:20:00'), '当周排班紧张，建议改期', TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 44 DAY), '10:00:00'), TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL 44 DAY), '10:00:00'))
ON DUPLICATE KEY UPDATE employee_id = VALUES(employee_id), department_id = VALUES(department_id),
  leave_type = VALUES(leave_type), start_date = VALUES(start_date), end_date = VALUES(end_date),
  duration_days = VALUES(duration_days), reason = VALUES(reason), status = VALUES(status),
  approver_id = VALUES(approver_id), approve_time = VALUES(approve_time),
  approve_comment = VALUES(approve_comment), created_at = VALUES(created_at),
  updated_at = VALUES(updated_at);

-- ============================================================
-- ⑦ 考勤：每组 3 人 × 近 30 天的工作日（约 20 天/人），漏卡约 10%
--    用 WEEKDAY() 过滤周末，日期全部随 CURDATE() 走；先按 demo 前缀清一次，
--    避免唯一键（employee_id, check_in_date, time_config_id）在跨天重跑时累积旧行。
-- ============================================================
DELETE FROM attendance_record WHERE employee_id LIKE 'demo-e-%';

INSERT INTO attendance_record (id, employee_id, time_config_id, check_in_date,
                               check_in_time, check_in_type, check_in_ip, created_at)
SELECT CONCAT('demo-att-', p.seq, '-', d.d), p.eid, 'tc1',
       DATE_SUB(CURDATE(), INTERVAL d.d DAY),
       TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL d.d DAY), '09:03:00'),
       'normal', CONCAT('192.168.1.', 100 + p.seq % 150),
       TIMESTAMP(DATE_SUB(CURDATE(), INTERVAL d.d DAY), '09:03:00')
FROM (
  SELECT 'demo-e-9006' AS eid, 9006 AS seq UNION ALL SELECT 'demo-e-9007' AS eid, 9007 AS seq UNION ALL SELECT 'demo-e-9008' AS eid, 9008 AS seq UNION ALL SELECT 'demo-e-9013' AS eid, 9013 AS seq UNION ALL SELECT 'demo-e-9014' AS eid, 9014 AS seq UNION ALL SELECT 'demo-e-9015' AS eid, 9015 AS seq UNION ALL SELECT 'demo-e-9020' AS eid, 9020 AS seq UNION ALL SELECT 'demo-e-9021' AS eid, 9021 AS seq UNION ALL SELECT 'demo-e-9022' AS eid, 9022 AS seq UNION ALL SELECT 'demo-e-9027' AS eid, 9027 AS seq UNION ALL SELECT 'demo-e-9028' AS eid, 9028 AS seq UNION ALL SELECT 'demo-e-9029' AS eid, 9029 AS seq UNION ALL SELECT 'demo-e-9034' AS eid, 9034 AS seq UNION ALL SELECT 'demo-e-9035' AS eid, 9035 AS seq UNION ALL SELECT 'demo-e-9036' AS eid, 9036 AS seq UNION ALL SELECT 'demo-e-9041' AS eid, 9041 AS seq UNION ALL SELECT 'demo-e-9042' AS eid, 9042 AS seq UNION ALL SELECT 'demo-e-9043' AS eid, 9043 AS seq UNION ALL SELECT 'demo-e-9047' AS eid, 9047 AS seq UNION ALL SELECT 'demo-e-9048' AS eid, 9048 AS seq UNION ALL SELECT 'demo-e-9049' AS eid, 9049 AS seq UNION ALL SELECT 'demo-e-9054' AS eid, 9054 AS seq UNION ALL SELECT 'demo-e-9055' AS eid, 9055 AS seq UNION ALL SELECT 'demo-e-9056' AS eid, 9056 AS seq UNION ALL SELECT 'demo-e-9062' AS eid, 9062 AS seq UNION ALL SELECT 'demo-e-9063' AS eid, 9063 AS seq UNION ALL SELECT 'demo-e-9064' AS eid, 9064 AS seq UNION ALL SELECT 'demo-e-9069' AS eid, 9069 AS seq UNION ALL SELECT 'demo-e-9070' AS eid, 9070 AS seq UNION ALL SELECT 'demo-e-9071' AS eid, 9071 AS seq UNION ALL SELECT 'demo-e-9076' AS eid, 9076 AS seq UNION ALL SELECT 'demo-e-9077' AS eid, 9077 AS seq UNION ALL SELECT 'demo-e-9078' AS eid, 9078 AS seq UNION ALL SELECT 'demo-e-9084' AS eid, 9084 AS seq UNION ALL SELECT 'demo-e-9085' AS eid, 9085 AS seq UNION ALL SELECT 'demo-e-9086' AS eid, 9086 AS seq UNION ALL SELECT 'demo-e-9092' AS eid, 9092 AS seq UNION ALL SELECT 'demo-e-9093' AS eid, 9093 AS seq UNION ALL SELECT 'demo-e-9094' AS eid, 9094 AS seq UNION ALL SELECT 'demo-e-9099' AS eid, 9099 AS seq UNION ALL SELECT 'demo-e-9100' AS eid, 9100 AS seq UNION ALL SELECT 'demo-e-9101' AS eid, 9101 AS seq UNION ALL SELECT 'demo-e-9106' AS eid, 9106 AS seq UNION ALL SELECT 'demo-e-9107' AS eid, 9107 AS seq UNION ALL SELECT 'demo-e-9108' AS eid, 9108 AS seq
) p
CROSS JOIN (
  SELECT 0 AS d UNION ALL SELECT 1 AS d UNION ALL SELECT 2 AS d UNION ALL SELECT 3 AS d UNION ALL SELECT 4 AS d UNION ALL SELECT 5 AS d UNION ALL SELECT 6 AS d UNION ALL SELECT 7 AS d UNION ALL SELECT 8 AS d UNION ALL SELECT 9 AS d UNION ALL SELECT 10 AS d UNION ALL SELECT 11 AS d UNION ALL SELECT 12 AS d UNION ALL SELECT 13 AS d UNION ALL SELECT 14 AS d UNION ALL SELECT 15 AS d UNION ALL SELECT 16 AS d UNION ALL SELECT 17 AS d UNION ALL SELECT 18 AS d UNION ALL SELECT 19 AS d UNION ALL SELECT 20 AS d UNION ALL SELECT 21 AS d UNION ALL SELECT 22 AS d UNION ALL SELECT 23 AS d UNION ALL SELECT 24 AS d UNION ALL SELECT 25 AS d UNION ALL SELECT 26 AS d UNION ALL SELECT 27 AS d UNION ALL SELECT 28 AS d UNION ALL SELECT 29 AS d
) d
WHERE WEEKDAY(DATE_SUB(CURDATE(), INTERVAL d.d DAY)) < 5
  AND MOD(d.d * 7 + p.seq, 10) <> 0
ON DUPLICATE KEY UPDATE check_in_date = VALUES(check_in_date),
  check_in_time = VALUES(check_in_time), check_in_type = VALUES(check_in_type),
  check_in_ip = VALUES(check_in_ip);

-- ============================================================
-- ⑧ 通知 8 条（近 14 天）：前 5 条全员已读，后 3 条全员未读（红点=3）
-- ============================================================
INSERT INTO notification (id, title, content, type, target_type, target_info,
                          publisher_id, publish_time, status, created_at, updated_at)
VALUES
  ('demo-notice-1', '关于 2026 年度总结会的通知', '本月末召开年度总结会，请各部门提前准备汇报材料。', 'announcement', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 13 DAY), 1, NOW(), NOW()),
  ('demo-notice-2', '新版考勤制度上线提醒', '考勤补卡流程已调整为线上申请，请按新流程操作。', 'notice', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 12 DAY), 1, NOW(), NOW()),
  ('demo-notice-3', '办公区消防演练安排', '本周五下午进行消防疏散演练，请听到警报后有序撤离。', 'notice', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 10 DAY), 1, NOW(), NOW()),
  ('demo-notice-4', '年度体检报名开始', '体检机构与套餐已确定，请在截止日前完成报名。', 'announcement', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 9 DAY), 1, NOW(), NOW()),
  ('demo-notice-5', '信息系统例行维护通知', '周六 22:00-24:00 进行系统维护，期间部分功能不可用。', 'notice', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 7 DAY), 1, NOW(), NOW()),
  ('demo-notice-6', '员工关怀计划启动', '新增心理咨询与弹性福利两项关怀服务，详见内网。', 'announcement', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 5 DAY), 1, NOW(), NOW()),
  ('demo-notice-7', '食堂菜单调整说明', '下月起食堂增加低脂窗口，欢迎反馈意见。', 'notice', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 3 DAY), 1, NOW(), NOW()),
  ('demo-notice-8', '年终绩效面谈安排', '各直属上级请在本月内完成下属绩效面谈并记录。', 'announcement', 'all', NULL, 'e4', DATE_SUB(NOW(), INTERVAL 1 DAY), 1, NOW(), NOW())
ON DUPLICATE KEY UPDATE title = VALUES(title), content = VALUES(content), type = VALUES(type),
  target_type = VALUES(target_type), publisher_id = VALUES(publisher_id),
  publish_time = VALUES(publish_time), status = VALUES(status);

-- 前 5 条给全部在职员工写已读回执（id 用 MD5 保证确定性且不超 36 字符）
INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-1', e.id)), 1, 24)),
       'demo-notice-1', e.user_id, 1, DATE_SUB(NOW(), INTERVAL 12 DAY)
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-2', e.id)), 1, 24)),
       'demo-notice-2', e.user_id, 1, DATE_SUB(NOW(), INTERVAL 11 DAY)
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-3', e.id)), 1, 24)),
       'demo-notice-3', e.user_id, 1, DATE_SUB(NOW(), INTERVAL 9 DAY)
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-4', e.id)), 1, 24)),
       'demo-notice-4', e.user_id, 1, DATE_SUB(NOW(), INTERVAL 8 DAY)
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-5', e.id)), 1, 24)),
       'demo-notice-5', e.user_id, 1, DATE_SUB(NOW(), INTERVAL 6 DAY)
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

-- 后 3 条给全部在职员工写未读回执（is_read=0、read_at=NULL）→ 重置后红点=3（B65）
INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-6', e.id)), 1, 24)),
       'demo-notice-6', e.user_id, 0, NULL
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-7', e.id)), 1, 24)),
       'demo-notice-7', e.user_id, 0, NULL
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

INSERT INTO notification_user (id, notification_id, user_id, is_read, read_at)
SELECT CONCAT('demo-nu-', MID(MD5(CONCAT('demo-notice-8', e.id)), 1, 24)),
       'demo-notice-8', e.user_id, 0, NULL
FROM sys_employee e WHERE e.status = 1
ON DUPLICATE KEY UPDATE is_read = VALUES(is_read), read_at = VALUES(read_at);

-- ============================================================
-- ⑦ 演示档案：一条 30 天内到期的档案（B83）
--    现在归档到期日全在 2036 年，「到期扫描」永远 0 份，看不出自动提醒。
--    幂等：按 archive_no 判重；file_id=6（weituoshu-1-stamped.pdf）已存在且未被归档，不新建 doc_file。
-- ============================================================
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

