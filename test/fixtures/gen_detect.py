# -*- coding: utf-8 -*-
"""生成识别层回归用的脱敏样本（B21）。

来源：桌面真实开题报告模板。只做三处改动：
1. 校名 "XX大学" → "示例大学"（原文没有真实姓名/学号，姓名与学号单元格为空）；
2. 表格末尾补两行 "合同编号 | ___" 与 "Ocean Vessel | ___"，用来验字典命中与别名命中；
3. 其余结构原样保留——尤其是"开题综述"在同一个单元格里重复三段的写法，
   它正是标签重复拼接（开题综述开题综述开题综述）的复现条件。

用法（需要 python-docx）：python test/fixtures/gen_detect.py [源文件]
"""
import os
import sys

from docx import Document

DEFAULT_SOURCE = r"C:\Users\wang\Desktop\模板文件\开题报告.docx"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "detect", "kaiti-desensitized.docx")

REPLACEMENTS = [("XX大学", "示例大学")]
EXTRA_ROWS = [("合同编号", ""), ("Ocean Vessel", "")]


def replace_in_paragraph(paragraph):
    changed = False
    for run in paragraph.runs:
        text = run.text
        new = text
        for old, repl in REPLACEMENTS:
            new = new.replace(old, repl)
        if new != text:
            run.text = new
            changed = True
    # 关键词被拆在多个 run 里时，按段落整体重写（只影响这一段的内联格式）
    if not changed and any(old in paragraph.text for old, _ in REPLACEMENTS):
        text = paragraph.text
        for old, repl in REPLACEMENTS:
            text = text.replace(old, repl)
        runs = paragraph.runs
        if runs:
            runs[0].text = text
            for run in runs[1:]:
                run.text = ""
            changed = True
    return changed


def replace_in_document(doc):
    for paragraph in doc.paragraphs:
        replace_in_paragraph(paragraph)
    for table in doc.tables:
        for row in table.rows:
            for cell in row.cells:
                for paragraph in cell.paragraphs:
                    replace_in_paragraph(paragraph)


def main():
    source = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_SOURCE
    doc = Document(source)
    replace_in_document(doc)
    table = doc.tables[-1]
    for label, value in EXTRA_ROWS:
        cells = table.add_row().cells
        cells[0].text = label
        cells[1].text = value
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    doc.save(OUT)
    print("saved", OUT, os.path.getsize(OUT), "bytes")


if __name__ == "__main__":
    main()
