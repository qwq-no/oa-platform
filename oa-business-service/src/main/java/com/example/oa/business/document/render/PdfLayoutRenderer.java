package com.example.oa.business.document.render;

import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * 按定位框在 PDF 上绘制文字。
 * <p>
 * 坐标全部是百分比，与纸张大小无关。文字超宽时自动缩字号，保证不溢出框外——
 * 正式文件里"字压到表格线上"比"字小一点"难看得多。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PdfLayoutRenderer {

    private static final float MIN_FONT_SIZE = 6f;

    private final CjkFontLoader fontLoader;

    /** 一个待绘制的框 */
    @Data
    @Builder
    public static class FieldBox {
        private int page;
        private float xPct;
        private float yPct;
        private float wPct;
        private float hPct;
        private String text;
        private float fontSize;
        private String align;
        private String color;
    }

    public byte[] render(byte[] pdf, List<FieldBox> boxes) {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFont font = fontLoader.load(doc);
            if (font == null) {
                throw new com.example.oa.common.exception.BusinessException(
                        "缺少中文字体，无法在 PDF 上绘制文字");
            }
            for (FieldBox box : boxes) {
                if (box.getText() == null || box.getText().isBlank()) {
                    continue;
                }
                if (box.getPage() < 1 || box.getPage() > doc.getNumberOfPages()) {
                    log.warn("跳过越界框: page={} text={}", box.getPage(), box.getText());
                    continue;
                }
                draw(doc, doc.getPage(box.getPage() - 1), font, box);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } catch (com.example.oa.common.exception.BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("按框绘制失败", e);
            throw new com.example.oa.common.exception.BusinessException("按框绘制失败: " + e.getMessage());
        }
    }

    private void draw(PDDocument doc, PDPage page, PDFont font, FieldBox box) throws Exception {
        PDRectangle media = page.getMediaBox();
        float pw = media.getWidth();
        float ph = media.getHeight();

        float x = pw * box.getXPct() / 100f;
        float w = pw * box.getWPct() / 100f;
        float h = ph * box.getHPct() / 100f;
        float top = ph * box.getYPct() / 100f;
        // PDF 原点在左下角
        float y = ph - top - h;

        float size = box.getFontSize() <= 0 ? 10f : box.getFontSize();
        String text = box.getText();
        while (size > MIN_FONT_SIZE && widthOf(font, text, size) > w) {
            size -= 0.5f;
        }

        float textWidth = widthOf(font, text, size);
        float startX = switch (box.getAlign() == null ? "LEFT" : box.getAlign().toUpperCase()) {
            case "CENTER" -> x + Math.max(0, (w - textWidth) / 2);
            case "RIGHT" -> x + Math.max(0, w - textWidth);
            default -> x;
        };
        // 垂直居中：基线大约在框中心下方 0.35 个字号
        float baseline = y + (h - size) / 2 + size * 0.15f;

        Color color = parseColor(box.getColor());
        try (PDPageContentStream cs = new PDPageContentStream(
                doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
            cs.beginText();
            cs.setFont(font, size);
            cs.setNonStrokingColor(color);
            cs.newLineAtOffset(startX, baseline);
            cs.showText(text);
            cs.endText();
        }
    }

    private float widthOf(PDFont font, String text, float size) {
        try {
            return font.getStringWidth(text) / 1000f * size;
        } catch (Exception e) {
            // 字体缺字时会抛异常，按字符数粗略估算
            return text.length() * size * 0.6f;
        }
    }

    private Color parseColor(String hex) {
        if (hex == null || hex.isBlank()) {
            return Color.BLACK;
        }
        String value = hex.startsWith("#") ? hex.substring(1) : hex;
        try {
            return new Color(Integer.parseInt(value, 16));
        } catch (Exception e) {
            return Color.BLACK;
        }
    }

}

