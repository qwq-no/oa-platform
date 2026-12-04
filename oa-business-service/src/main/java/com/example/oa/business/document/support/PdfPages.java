package com.example.oa.business.document.support;

import com.example.oa.common.exception.BusinessException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * PDF 页数：盖章（骑缝要不要跨页）和预览（page-count 接口）共用这一份实现。
 */
public final class PdfPages {

    private PdfPages() {
    }

    public static int count(byte[] pdf) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        } catch (Exception e) {
            throw new BusinessException("读取 PDF 页数失败: " + e.getMessage());
        }
    }
}
