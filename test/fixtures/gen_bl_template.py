# -*- coding: utf-8 -*-
"""提单（BL）模板：占位符与 BL 字段字典对应，用于语义配对对比实验。"""
from docx import Document

doc = Document()
doc.add_heading("BILL OF LADING（系统填充）", level=1)

table = doc.add_table(rows=0, cols=2)
table.style = "Table Grid"

rows = [
    ("Shipper", "${shipper}"),
    ("Consignee", "${consignee}"),
    ("Notify Party", "${notify}"),
    ("Port of Loading", "${pol}"),
    ("Port of Discharge", "${pod}"),
    ("Containers", "${containers}"),
]

for label, value in rows:
    cells = table.add_row().cells
    cells[0].text = label
    cells[1].text = value

doc.save("bl-template.docx")
print("saved: bl-template.docx")
