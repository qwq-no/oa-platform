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
 */
@Slf4j
@Service
public class StampService {

    /**
     * @param page     页码，从 1 开始
     * @param xPct     左上角 X 占页宽百分比
     * @param yPct     左上角 Y 占页高百分比（自页面顶部算）
     * @param diameterPct 印章边长占页宽百分比（diameterMm 为空时才用它）
     * @param diameterMm 印章边长毫米数；有值时按物理尺寸绘制，换纸张不变形
     * @param opacity  0.0~1.0
     */
    public byte[] stamp(byte[] pdf, byte[] sealPng, int page, BigDecimal xPct, BigDecimal yPct,
                        BigDecimal diameterPct, BigDecimal diameterMm, BigDecimal opacity) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            if (page < 1 || page > doc.getNumberOfPages()) {
                throw new BusinessException("页码越界: " + page + "，文档共 " + doc.getNumberOfPages() + " 页");
            }
            PDPage target = doc.getPage(page - 1);
            float pageW = target.getMediaBox().getWidth();
            float pageH = target.getMediaBox().getHeight();

            float width = mmToPoints(diameterMm) > 0
                    ? mmToPoints(diameterMm)
                    : pageW * diameterPct.floatValue() / 100f;

            PDImageXObject image = PDImageXObject.createFromByteArray(doc, sealPng, "seal");
            // 按图片原始宽高比绘制：圆形/方形公章就是方的，条章不会被压成方
            float aspect = image.getWidth() <= 0 ? 1f : (float) image.getHeight() / image.getWidth();
            float height = width * aspect;

            float x = pageW * xPct.floatValue() / 100f;
            // 顶部百分比 → 底部原点坐标
            float y = pageH - (pageH * yPct.floatValue() / 100f) - height;

            try (PDPageContentStream cs = new PDPageContentStream(
                    doc, target, PDPageContentStream.AppendMode.APPEND, true, true)) {
                float alpha = opacity == null ? 1f : Math.max(0f, Math.min(1f, opacity.floatValue()));
                PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
                gs.setNonStrokingAlphaConstant(alpha);
                gs.setStrokingAlphaConstant(alpha);
                cs.setGraphicsStateParameters(gs);
                cs.drawImage(image, x, y, width, height);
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
