# -*- coding: utf-8 -*-
"""段落式表单样例：无表格，仅"标签：值"，用于验证段落抽取路径。"""
from docx import Document

doc = Document()
doc.add_paragraph("直 發 單 切 結 書")
doc.add_paragraph("本公司  建華國際實業股份有限公司  為在中華民國合法設立之貨物承攬運送人")
doc.add_paragraph("船名/航次：EVER GIVEN V.2409    S/O：SO-2024-0001")
doc.add_paragraph("英文名稱：JIANHUA INTERNATIONAL CO., LTD.")
doc.add_paragraph("地址：台北市中山區南京東路二段 100 號")
doc.add_paragraph("電話：02-2511-0000    聯繫人：王小明")
doc.add_paragraph("承攬運送業核准號碼：TW-12345678")

doc.save("sample-paragraph-form.docx")
print("saved: sample-paragraph-form.docx")
