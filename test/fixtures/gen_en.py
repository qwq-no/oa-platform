# -*- coding: utf-8 -*-
"""英文单证样例：验证同一套网格解析/方向判定/规则抽取在英文版式上同样可用。"""
from docx import Document

doc = Document()
doc.add_heading("BOOKING NOTE", level=1)
doc.add_paragraph("Please complete all fields marked with *.")

table = doc.add_table(rows=0, cols=2)
table.style = "Table Grid"

rows = [
    ("Booking No.", "BK-2024-7788"),
    ("Shipper", "SHANGHAI OCEAN LOGISTICS CO., LTD."),
    ("Consignee", "NINGBO HAILIAN TRADING CO., LTD."),
    ("Port of Loading", "SHANGHAI"),
    ("Port of Discharge", "SINGAPORE"),
    ("ETD", "2024-09-20"),
    ("ETA", "2024-10-20"),
    ("Commodity", "MACHINERY PARTS"),
    ("Container Type", "40HQ x 1"),
    ("Gross Weight", "18500 KGS"),
    ("Freight Amount", "CNY 125,000.00"),
]

for label, value in rows:
    cells = table.add_row().cells
    cells[0].text = label
    cells[1].text = value

doc.save("sample-booking-en.docx")
print("saved: sample-booking-en.docx")
