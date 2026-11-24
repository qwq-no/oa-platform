-- =============================================================
-- 提单（BL）字段字典：语义配对对比实验用
-- =============================================================

SET NAMES utf8mb4;

INSERT IGNORE INTO doc_field_dict (doc_type, field_key, label, synonyms, value_type, format_rule, sample, required, sort_no)
VALUES
    ('BL', 'shipper',    '托运人',   JSON_ARRAY('Shipper', 'Shipper/Exporter', '发货人'), 'STRING', NULL, 'APRIL FINE PAPER TRADING', 1, 1),
    ('BL', 'consignee',  '收货人',   JSON_ARRAY('Consignee', 'To the Order of', '收货人'), 'STRING', NULL, 'VITAL SOLUTIONS PTE. LTD', 1, 2),
    ('BL', 'notify',     '通知人',   JSON_ARRAY('Notify', 'Notify Party', '通知人'), 'STRING', NULL, 'KTP CO., LTD', 0, 3),
    ('BL', 'pol',        '装货港',   JSON_ARRAY('Port of Loading', 'POL', 'Load Port', '装货港'), 'STRING', NULL, 'SINGAPORE', 1, 4),
    ('BL', 'pod',        '卸货港',   JSON_ARRAY('Port of Discharge', 'POD', 'Discharge Port', '卸货港'), 'STRING', NULL, 'MOMBASA', 1, 5),
    ('BL', 'containers', '箱量',     JSON_ARRAY('Total Containers', 'No. of Containers', 'Container Count', '箱量'), 'STRING', NULL, '11 x 40''HC', 0, 6);

INSERT IGNORE INTO doc_type (code, name, active) VALUES ('BL', '提单', 1);
