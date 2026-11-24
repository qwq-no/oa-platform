# -*- coding: utf-8 -*-
"""生成含合并单元格的样例：横向合并表头（span=3）、纵向合并首列（row_span=2）。"""
from docx import Document

doc = Document()
doc.add_heading("合并单元格样例", level=2)

table = doc.add_table(rows=4, cols=3)
table.style = "Table Grid"

table.cell(0, 0).text = "基本信息"
table.cell(0, 0).merge(table.cell(0, 2))

table.cell(1, 0).text = "合同编号"
table.cell(1, 1).text = "HT-2024-0912"
table.cell(1, 2).text = "签订地点 上海"

table.cell(2, 0).text = "收货信息"
table.cell(2, 1).text = "收货人"
table.cell(2, 2).text = "宁波海联贸易有限公司"

table.cell(3, 0).merge(table.cell(3, 0))  # 占位，保持行列一致
table.cell(3, 1).text = "联系电话"
table.cell(3, 2).text = "0574-12345678"

# 先合并再写值：纵向合并第 2、3 行首列
table.cell(2, 0).merge(table.cell(3, 0))

doc.save("sample-merged.docx")
print("saved: sample-merged.docx")
