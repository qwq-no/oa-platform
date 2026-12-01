-- =============================================================
-- 补齐 BL / 托书的字段字典（含别名）
-- 目标：模板上的标签能直接查到 field_key，不依赖模型
-- 说明：标签匹配前会做归一化（去括号注解、去空格、转小写），
--      所以 "Shipper(发货人)" 和 "shipper" 等价，别名里写原样即可
-- =============================================================

SET NAMES utf8mb4;

INSERT IGNORE INTO doc_type (code, name, active) VALUES ('BL', '提单', 1);

INSERT IGNORE INTO doc_field_dict (doc_type, field_key, label, synonyms, value_type, format_rule, sample, required, sort_no) VALUES
('BL', 'bookingNo',        '委托编号', JSON_ARRAY('Booking No', 'Booking Number', '订舱号', '委托书编号'), 'STRING', NULL, 'SHHS20261201001', 1, 10),
('BL', 'operator',         '订舱操作', JSON_ARRAY('Operator', '操作员', '订舱员'), 'STRING', NULL, '张三', 0, 11),
('BL', 'phone',            '电话',     JSON_ARRAY('Tel', 'Telephone', '联系电话', 'TEL'), 'STRING', NULL, '021-58880000', 0, 12),
('BL', 'email',            '邮箱',     JSON_ARRAY('Email', 'E-mail', 'Mail'), 'STRING', NULL, 'ops@example.com', 0, 13),
('BL', 'remark',           '订舱备注', JSON_ARRAY('Remark', 'Remarks', '备注', 'Note'), 'STRING', NULL, '需冷藏', 0, 14),
('BL', 'carrier',          '船东',     JSON_ARRAY('Carrier', '承运人', '船公司'), 'STRING', NULL, 'COSCO', 0, 15),
('BL', 'vessel',           '船名',     JSON_ARRAY('Ocean Vessel', 'Vessel', 'Vessel Name', '船舶'), 'STRING', NULL, 'EVER GIVEN', 1, 16),
('BL', 'voyage',           '航次',     JSON_ARRAY('Voy No.', 'Voyage', 'Voyage No', '航次号'), 'STRING', NULL, 'V.2409E', 0, 17),
('BL', 'containerType',    '箱型',     JSON_ARRAY('Container Type', '箱型/箱量', '柜型'), 'STRING', NULL, '2 x 40''HC', 0, 18),
('BL', 'etd',              '预计开船', JSON_ARRAY('ETD', 'Estimated Time of Departure', '开船日期', '起运日期'), 'DATE', 'yyyy-MM-dd', '2026-12-05', 1, 19),
('BL', 'placeOfReceipt',   '收货地点', JSON_ARRAY('Place of Receipt', '收货地'), 'STRING', NULL, 'SHANGHAI', 0, 20),
('BL', 'placeOfDelivery',  '目的港',   JSON_ARRAY('Place of Delivery', '交货地', '交货地点'), 'STRING', NULL, 'ROTTERDAM', 0, 21),
('BL', 'finalDestination', '目的地',   JSON_ARRAY('Final Destination', '最终目的地'), 'STRING', NULL, 'ROTTERDAM', 0, 22),
('BL', 'termsOfCarriage',  '运输条款', JSON_ARRAY('Terms of carriage', 'Terms of Carriage', '运输条件'), 'STRING', NULL, 'CY-CY', 0, 23),
('BL', 'freightTerms',     '付款方式', JSON_ARRAY('Freight and charges', 'Freight Terms', '运费条款', '付费方式'), 'STRING', NULL, 'PREPAID', 0, 24),
('BL', 'freightPayableAt', '付款地',   JSON_ARRAY('Freight Payable at', '运费支付地'), 'STRING', NULL, 'SHANGHAI', 0, 25),
('BL', 'originals',        '正本份数', JSON_ARRAY('No. of Original B/L', 'No. of Original B/L(FCR)Required', 'Original B/L', '正本提单份数'), 'STRING', NULL, '3', 0, 26),
('BL', 'marks',            '唛头',     JSON_ARRAY('Marks', 'Shipping Marks', '唛头号'), 'STRING', NULL, 'N/M', 0, 27),
('BL', 'packages',         '箱数或件数', JSON_ARRAY('No. of Containers or Pkgs.', 'No. of Packages', 'Packages', '件数'), 'STRING', NULL, '120 CTNS', 0, 28),
('BL', 'goodsDesc',        '货名',     JSON_ARRAY('Description of Goods', 'Kind of packages:Description of Goods', 'Description', '品名', '货物描述'), 'STRING', NULL, 'FURNITURE', 1, 29),
('BL', 'grossWeight',      '毛重',     JSON_ARRAY('Gross Weight', 'G.W.', '毛重（公斤）', 'GROSS WEIGHT'), 'NUMBER', NULL, '12000.00', 0, 30),
('BL', 'measurement',      '尺码',     JSON_ARRAY('Measurement', 'Meas.', '尺码（立方米）', '体积'), 'NUMBER', NULL, '28.500', 0, 31),
('BL', 'totalPackages',    '总件数',   JSON_ARRAY('Total Number of Containers or Packages', 'Total Packages', '总箱量'), 'STRING', NULL, 'SAY ONE HUNDRED TWENTY CARTONS ONLY', 0, 32);

-- 已有 6 个字段补别名（装货港要认“起运港”，卸货港要认“中转港”）
UPDATE doc_field_dict
SET synonyms = JSON_ARRAY('Shipper', 'Shipper/Exporter', '发货人', '托运人', 'Shipper(发货人)')
WHERE doc_type = 'BL' AND field_key = 'shipper';

UPDATE doc_field_dict
SET synonyms = JSON_ARRAY('Consignee', 'To the Order of', '收货人', 'Consignee(收货人)')
WHERE doc_type = 'BL' AND field_key = 'consignee';

UPDATE doc_field_dict
SET synonyms = JSON_ARRAY('Notify', 'Notify Party', '通知人', 'Notify Party(通知人)')
WHERE doc_type = 'BL' AND field_key = 'notify';

UPDATE doc_field_dict
SET synonyms = JSON_ARRAY('Port of Loading', 'POL', 'Load Port', '装货港', '起运港', 'Port of Loading(起运港)')
WHERE doc_type = 'BL' AND field_key = 'pol';

UPDATE doc_field_dict
SET synonyms = JSON_ARRAY('Port of Discharge', 'POD', 'Discharge Port', '卸货港', '中转港', 'Port of Discharge(中转港)')
WHERE doc_type = 'BL' AND field_key = 'pod';

UPDATE doc_field_dict
SET synonyms = JSON_ARRAY('Total Containers', 'No. of Containers', 'Container Count', '箱量', '箱型/箱量')
WHERE doc_type = 'BL' AND field_key = 'containers';
