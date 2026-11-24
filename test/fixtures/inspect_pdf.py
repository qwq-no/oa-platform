# -*- coding: utf-8 -*-
"""粗检 PDF：解压所有 FlateDecode 流，找出嵌入字体名，判断中文是否可显示。"""
import re
import sys
import zlib

path = sys.argv[1] if len(sys.argv) > 1 else "sample-contract.pdf"
raw = open(path, "rb").read()

streams = re.findall(rb"stream\r?\n(.*?)endstream", raw, re.S)
fonts = set()
for s in streams:
    try:
        data = zlib.decompress(s)
    except Exception:
        data = s
    for m in re.finditer(rb"/(BaseFont|FontName)\s*/([A-Za-z0-9\+\-_,]+)", data):
        fonts.add(m.group(2).decode("latin-1"))

# 字体描述符里也会出现名字
for m in re.finditer(rb"/(BaseFont|FontName)\s*/([A-Za-z0-9\+\-_,]+)", raw):
    fonts.add(m.group(2).decode("latin-1"))

print("streams:", len(streams))
print("fonts:", sorted(fonts) or "(none found)")
cjk = [f for f in fonts if any(k in f for k in ("Noto", "CJK", "Sim", "Hei", "Song", "Ming"))]
print("cjk-candidates:", sorted(cjk) or "(none)")
