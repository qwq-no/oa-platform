package com.example.oa.business.document.service;

import com.example.oa.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;

/**
 * 叠印章。
 * <p>
 * 坐标用百分比：与纸张大小、DPI 无关，换模板或打印机不用重配。
 * PDF 的原点在左下角，所以 Y 需要从"距顶部百分比"换算过来。
 * <p>
 * 骑缝章走 {@link #stampClipped}：整图照画，但只有一半落在页面内，靠页边界裁掉另一半。
 */
@Slf4j
@Service
public class StampService {

    /** 骑缝时可见的是哪一半 */
    public enum Half {
        /** 图片左半：落在本页右边缘 */
        LEFT,
        /** 图片右半：落在下一页左边缘 */
        RIGHT
    }

    /**
     * @param page     页码，从 1 开始
     * @param xPct     左上角 X 占页宽百分比
     * @param yPct     左上角 Y 占页高百分比（自页面顶部算）
     * @param widthMm  印章物理宽度(mm)，来自印章自身的规格
     * @param heightMm 印章物理高度(mm)；为空时按宽高比/正方形
     * @param diameterPct 老参数：没有 mm 时才用它
     * @param opacity  0.0~1.0
     */
    public byte[] stamp(byte[] pdf, byte[] sealPng, int page, BigDecimal xPct, BigDecimal yPct,
                        BigDecimal widthMm, BigDecimal heightMm, BigDecimal diameterPct, BigDecimal opacity) {
        return draw(pdf, sealPng, page, xPct, yPct, widthMm, heightMm, diameterPct, opacity, null);
    }

    /**
     * 骑缝：整图绘制 + 裁剪到页内，只有一半露在页边。
     *
     * @param page  要贴的那一页（从 1 开始）
     * @param half  LEFT = 本页右缘显示图片左半；RIGHT = 本页左缘显示图片右半
     * @param yPct  两半共用的顶部高度
     */
    public byte[] stampClipped(byte[] pdf, byte[] sealPng, int page, BigDecimal yPct,
                               BigDecimal widthMm, BigDecimal heightMm, BigDecimal diameterPct,
                               BigDecimal opacity, Half half) {
        if (half == null) {
            throw new BusinessException("骑缝章必须指定显示哪一半");
        }
        return draw(pdf, sealPng, page, null, yPct, widthMm, heightMm, diameterPct, opacity, half);
    }

    private byte[] draw(byte[] pdf, byte[] sealPng, int page, BigDecimal xPct, BigDecimal yPct,
                        BigDecimal widthMm, BigDecimal heightMm, BigDecimal diameterPct,
                        BigDecimal opacity, Half half) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            if (page < 1 || page > doc.getNumberOfPages()) {
                throw new BusinessException("页码越界: " + page + "，文档共 " + doc.getNumberOfPages() + " 页");
            }
            PDPage target = doc.getPage(page - 1);
            float pageW = target.getMediaBox().getWidth();
            float pageH = target.getMediaBox().getHeight();

            PDImageXObject image = PDImageXObject.createFromByteArray(doc, sealPng, "seal");
            float width;
            float height;
            if (widthMm != null && widthMm.floatValue() > 0) {
                // 尺寸由印章规格决定，与图片像素、页面大小都无关
                width = mmToPoints(widthMm);
                height = heightMm != null && heightMm.floatValue() > 0
                        ? mmToPoints(heightMm)
                        : width;
            } else {
                // 没有规格的旧印章：按页宽百分比，保持图片原始比例
                width = pageW * diameterPct.floatValue() / 100f;
                float aspect = image.getWidth() <= 0 ? 1f : (float) image.getHeight() / image.getWidth();
                height = width * aspect;
            }

            float x;
            if (half == null) {
                x = pageW * xPct.floatValue() / 100f;
            } else {
                // LEFT：图片左半贴本页右缘；RIGHT：图片右半贴本页左缘（x 为负，左半在页外）
                x = (half == Half.LEFT ? pageW : 0f) - width / 2f;
            }
            // 顶部百分比 → 底部原点坐标
            float y = pageH - (pageH * yPct.floatValue() / 100f) - height;

            try (PDPageContentStream cs = new PDPageContentStream(
                    doc, target, PDPageContentStream.AppendMode.APPEND, true, true)) {
                float alpha = opacity == null ? 1f : Math.max(0f, Math.min(1f, opacity.floatValue()));
                PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
                gs.setNonStrokingAlphaConstant(alpha);
                gs.setStrokingAlphaConstant(alpha);
                cs.setGraphicsStateParameters(gs);
                if (half != null) {
                    // 显式裁剪到页面：页外那半不落到 PDF 内容里，打印/预览都不会漏
                    cs.saveGraphicsState();
                    cs.addRect(0, 0, pageW, pageH);
                    cs.clip();
                }
                cs.drawImage(image, x, y, width, height);
                if (half != null) {
                    cs.restoreGraphicsState();
                }
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("叠章失败", e);
            throw new BusinessException("叠章失败: " + e.getMessage());
        }
    }

    /** mm → PDF 点（1pt = 1/72 英寸，1 英寸 = 25.4mm） */
    private float mmToPoints(BigDecimal mm) {
        return mm == null ? 0f : mm.floatValue() / 25.4f * 72f;
    }
}
