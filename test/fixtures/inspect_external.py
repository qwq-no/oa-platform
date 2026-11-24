# -*- coding: utf-8 -*-
"""粗查外部 docx：表格数量、行列、合并单元格、文本样例。用于判断能否作为对账样本。"""
import glob
import os
import sys

from docx import Document

src = sys.argv[1] if len(sys.argv) > 1 else r"C:\Users\wang\Desktop\attachments"

for path in sorted(glob.glob(os.path.join(src, "*.docx"))):
    name = os.path.basename(path)
    try:
        doc = Document(path)
    except Exception as exc:  # noqa: BLE001
        print(f"{name}: 打开失败 {exc}")
        continue

    tables = doc.tables
    paras = [p.text.strip() for p in doc.paragraphs if p.text.strip()]
    print(f"\n=== {name}  段落 {len(paras)}  表格 {len(tables)} ===")
    if paras:
        print("  段落首行:", paras[0][:80])

    for ti, t in enumerate(tables):
        merged_h = merged_v = 0
        for row in t.rows:
            seen = set()
            for cell in row.cells:
                if id(cell._tc) in seen:
                    merged_h += 1
                else:
                    seen.add(id(cell._tc))
        print(f"  表{ti}: {len(t.rows)} 行 x {len(t.columns)} 列  合并格约 {merged_h}")
        for row in t.rows[:6]:
            vals = [c.text.strip().replace("\n", " ")[:24] for c in row.cells]
            print("    |", " | ".join(vals))
