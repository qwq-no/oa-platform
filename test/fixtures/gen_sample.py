# -*- coding: utf-8 -*-
"""生成 M0 冒烟用的中文 docx 样例（含段落与表格，供 Gotenberg 转换与后续抽取测试复用）。"""
from docx import Document
from docx.shared import Pt

doc = Document()

doc.add_heading("货物运输委托书", level=1)

p = doc.add_paragraph("本委托书由托运人填写，经承运人确认后生效。请如实填写以下各项，")
p.add_run("带 * 号为必填项。")

table = doc.add_table(rows=0, cols=2)
table.style = "Table Grid"

rows = [
    ("合同编号", "HT-2024-0912"),
    ("托运人", "上海远洋物流有限公司"),
    ("收货人", "宁波海联贸易有限公司"),
    ("起运港", "上海"),
    ("目的港", "新加坡"),
    ("开船日期", "2024-09-20"),
    ("到港日期", "2024-10-20"),
    ("货物名称", "机械配件"),
    ("箱型数量", "40HQ×1"),
    ("货物毛重", "18500 KGS"),
    ("运费金额", "人民币 125,000.00 元"),
    ("金额大写", "壹拾贰万伍仟元整"),
]

for label, value in rows:
    cells = table.add_row().cells
    cells[0].text = label
    cells[1].text = value

doc.add_paragraph("")
doc.add_paragraph("经办人签字：____________　　　日期：____________")

for para in doc.paragraphs:
    for run in para.runs:
        run.font.name = "SimSun"
        run.font.size = Pt(11)

out = "sample-contract.docx"
doc.save(out)
print("saved:", out)
