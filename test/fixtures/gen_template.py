# -*- coding: utf-8 -*-
"""生成带 ${占位符} 的模板样例，用于模板解析与渲染测试。"""
from docx import Document

doc = Document()
doc.add_heading("货物运输委托书（模板）", level=1)
doc.add_paragraph("本文件由系统按字段自动填充，${contractNo} 为委托书编号。")

table = doc.add_table(rows=0, cols=2)
table.style = "Table Grid"

rows = [
    ("合同编号", "${contractNo}"),
    ("托运人", "${shipper}"),
    ("起运港", "${pol}"),
    ("开船日期", "${etd}"),
    ("运费金额", "${amount}"),
]

for label, value in rows:
    cells = table.add_row().cells
    cells[0].text = label
    cells[1].text = value

doc.add_paragraph("经办人：${operator}　　日期：${signDate}")

doc.save("sample-template.docx")
print("saved: sample-template.docx")
