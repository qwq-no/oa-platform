package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.extract.model.ParagraphLine;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次解析得到的文档模型：表格网格 + 正文段落。
 * <p>
 * 两类内容一起交给抽取层，避免"段落式表单零命中且无提示"。
 */
@Data
public class DocModel {

    private final List<GridTable> tables = new ArrayList<>();
    private final List<ParagraphLine> paragraphs = new ArrayList<>();

    public boolean isEmpty() {
        return tables.isEmpty() && paragraphs.isEmpty();
    }
}
