-- =============================================================
-- 文档模块：合同类字段字典（M2 演示数据）
-- 说明：运行时字段名录以模板占位符为准，本表只提供标签与同义词
-- =============================================================

SET NAMES utf8mb4;

INSERT IGNORE INTO doc_field_dict (doc_type, field_key, label, synonyms, value_type, format_rule, sample, required, sort_no)
VALUES
    ('CONTRACT', 'contractNo',    '合同编号', JSON_ARRAY('合同编号', '合同号', '单号'), 'STRING',   NULL, 'HT-2024-0912', 1, 1),
    ('CONTRACT', 'shipper',       '托运人',   JSON_ARRAY('托运人', '发货人', '委托方'), 'STRING', NULL, '上海远洋物流有限公司', 0, 2),
    ('CONTRACT', 'consignee',     '收货人',   JSON_ARRAY('收货人', '收货单位'), 'STRING', NULL, '宁波海联贸易有限公司', 0, 3),
    ('CONTRACT', 'pol',           '起运港',   JSON_ARRAY('起运港', '装运港', '发货港'), 'STRING', NULL, '上海', 0, 4),
    ('CONTRACT', 'pod',           '目的港',   JSON_ARRAY('目的港', '卸货港', '到货港'), 'STRING', NULL, '新加坡', 0, 5),
    ('CONTRACT', 'etd',           '开船日期', JSON_ARRAY('开船日期', '开航日期', '装船日期'), 'DATE', '^\\d{4}-\\d{2}-\\d{2}$', '2024-09-20', 0, 6),
    ('CONTRACT', 'eta',           '到港日期', JSON_ARRAY('到港日期', '抵达日期'), 'DATE', '^\\d{4}-\\d{2}-\\d{2}$', '2024-10-20', 0, 7),
    ('CONTRACT', 'cargoName',     '货物名称', JSON_ARRAY('货物名称', '品名', '货名'), 'STRING', NULL, '机械配件', 0, 8),
    ('CONTRACT', 'containerQty',  '箱型数量', JSON_ARRAY('箱型数量', '箱型', '数量'), 'STRING', NULL, '40HQ×1', 0, 9),
    ('CONTRACT', 'grossWeight',   '货物毛重', JSON_ARRAY('货物毛重', '毛重'), 'STRING', NULL, '18500 KGS', 0, 10),
    ('CONTRACT', 'amount',        '运费金额', JSON_ARRAY('运费金额', '金额', '总价'), 'AMOUNT', NULL, '人民币 125,000.00 元', 0, 11),
    ('CONTRACT', 'amountInWords', '金额大写', JSON_ARRAY('金额大写', '大写'), 'STRING', NULL, '壹拾贰万伍仟元整', 0, 12);
