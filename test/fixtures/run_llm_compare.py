# -*- coding: utf-8 -*-
"""语义配对对比实验：同一批提单，规则版 vs 规则+模型。

成本控制：整批只调用一次模板上传 + 每份文档一次抽取（模型只在规则未命中时被调用）。
"""
import glob
import json
import os
import subprocess
import sys
import urllib.request

BASE = "http://127.0.0.1:8082"
FIXTURE = os.path.dirname(os.path.abspath(__file__))
DOCS = os.path.join(FIXTURE, "external")
PY = sys.executable


def token():
    out = subprocess.run([PY, os.path.join(FIXTURE, "make_jwt.py")], capture_output=True, text=True)
    return out.stdout.strip()


TOKEN = token()


def post(path, data=None, files=None):
    req = urllib.request.Request(BASE + path, method="POST")
    req.add_header("Authorization", "Bearer " + TOKEN)
    if files:
        boundary = "----oaboundary"
        body = b""
        for name, (fname, content, ctype) in files.items():
            body += f"--{boundary}\r\n".encode()
            body += f'Content-Disposition: form-data; name="{name}"; filename="{fname}"\r\n'.encode()
            body += f"Content-Type: {ctype}\r\n\r\n".encode()
            body += content + b"\r\n"
        for name, value in (data or {}).items():
            body += f"--{boundary}\r\n".encode()
            body += f'Content-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode()
        body += f"--{boundary}--\r\n".encode()
        req.add_header("Content-Type", f"multipart/form-data; boundary={boundary}")
        req.data = body
    with urllib.request.urlopen(req, timeout=120) as resp:
        return json.loads(resp.read().decode())


def post_params(path, params):
    qs = "&".join(f"{k}={v}" for k, v in params.items())
    return post(f"{path}?{qs}")


def upload(path, filename, data, extra=None):
    return post(path, data=extra, files={"file": (filename, data, "application/octet-stream")})


def main():
    template_path = os.path.join(FIXTURE, "bl-template.docx")
    with open(template_path, "rb") as f:
        tpl = upload("/document/templates", "bl-template.docx", f.read(),
                     {"code": "TPL-BL", "name": "提单模板", "docType": "BL"})
    template_id = tpl["data"]["id"]
    print(f"templateId={template_id} placeholders={list(tpl['data']['fieldMap'].keys())}")

    files = sorted(glob.glob(os.path.join(DOCS, "*.docx")))
    rows = []
    for path in files:
        name = os.path.basename(path)
        with open(path, "rb") as f:
            up = upload("/document/files", name, f.read())
        res = post_params("/document/extract", {"fileId": up["data"]["id"], "templateId": template_id})
        items = res["data"]["items"]
        total = len(items)
        rule = sum(1 for i in items if i["status"] == "MATCHED" and i.get("extractionMode") == "RULE_BASED")
        llm = sum(1 for i in items if i["status"] == "MATCHED" and i.get("extractionMode") == "LLM_ASSISTED")
        unmatched = [i["fieldKey"] for i in items if i["status"] != "MATCHED"]
        rows.append((name, total, rule, llm, unmatched))
        print(f"{name:28} 字段={total} 规则={rule} 模型={llm} 合计={rule+llm} 未识别={unmatched}")

    total_fields = sum(r[1] for r in rows)
    total_rule = sum(r[2] for r in rows)
    total_llm = sum(r[3] for r in rows)
    print(f"\n合计：字段 {total_fields}，规则命中 {total_rule}，模型补 {total_llm}，"
          f"合计命中 {total_rule + total_llm}（{(total_rule + total_llm) / total_fields:.1%}）")


if __name__ == "__main__":
    main()

