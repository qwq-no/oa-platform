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
import java.util.ArrayList;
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
        /** 可容纳行数，默认 1 */
        private int rows = 1;
        /** 先用白底盖住底稿原有内容（底稿印了单位或旧值时用） */
        private boolean cover;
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

        int maxLines = Math.max(1, box.getRows());
        float size = box.getFontSize() <= 0 ? 10f : box.getFontSize();

        // 先按原字号折行；放不下就缩字号，缩到下限还放不下就截断加省略号
        List<String> lines = wrap(font, box.getText(), size, w, maxLines);
        while (lines.size() > maxLines && size > MIN_FONT_SIZE) {
            size -= 0.5f;
            lines = wrap(font, box.getText(), size, w, maxLines);
        }
        if (lines.size() > maxLines) {
            lines = truncate(font, box.getText(), size, w, maxLines);
            log.warn("值超出 {} 行，已截断: {}", maxLines, box.getText());
        }

        float lineHeight = size * 1.25f;
        // 垂直居中
        float blockHeight = lineHeight * lines.size();
        float firstBaseline = y + (h - blockHeight) / 2 + size;

        Color color = parseColor(box.getColor());
        try (PDPageContentStream cs = new PDPageContentStream(
                doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
            // 先盖后写：底稿里预印的单位/旧值会被白底挡掉
            if (box.isCover()) {
                cs.setNonStrokingColor(Color.WHITE);
                // 稍微外扩一点，避免字边缘露出来
                float pad = 1f;
                cs.addRect(x - pad, y - pad, w + pad * 2, h + pad * 2);
                cs.fill();
            }
            cs.setFont(font, size);
            cs.setNonStrokingColor(color);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                float textWidth = widthOf(font, line, size);
                float startX = switch (box.getAlign() == null ? "LEFT" : box.getAlign().toUpperCase()) {
                    case "CENTER" -> x + Math.max(0, (w - textWidth) / 2);
                    case "RIGHT" -> x + Math.max(0, w - textWidth);
                    default -> x;
                };
                float baseline = firstBaseline - i * lineHeight;
                cs.beginText();
                cs.newLineAtOffset(startX, baseline);
                cs.showText(line);
                cs.endText();
            }
        }
    }

    /** 按宽度贪心折行：中文按字断，西文尽量在空格处断 */
    private List<String> wrap(PDFont font, String text, float size, float maxWidth, int limit) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            StringBuilder current = new StringBuilder();
            for (int i = 0; i < paragraph.length(); i++) {
                char c = paragraph.charAt(i);
                current.append(c);
                if (widthOf(font, current.toString(), size) > maxWidth && current.length() > 1) {
                    // 回退一个字符，把断点让给下一行
                    int cut = current.length() - 1;
                    if (isLatin(c) && cut > 0) {
                        int space = current.lastIndexOf(" ", cut);
                        if (space > 0) {
                            cut = space + 1;
                        }
                    }
                    lines.add(current.substring(0, cut).stripTrailing());
                    String rest = current.substring(cut);
                    current = new StringBuilder(rest);
                    if (lines.size() > limit) {
                        return lines;
                    }
                }
            }
            lines.add(current.toString());
            if (lines.size() > limit) {
                return lines;
            }
        }
        return lines;
    }

    /** 超出上限：保留能放下的前 N 行，最后一行末尾加省略号 */
    private List<String> truncate(PDFont font, String text, float size, float maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>(wrap(font, text, size, maxWidth, maxLines));
        if (lines.size() > maxLines) {
            lines = new ArrayList<>(lines.subList(0, maxLines));
        }
        if (lines.isEmpty()) {
            lines.add("…");
            return lines;
        }
        String last = lines.get(lines.size() - 1);
        while (!last.isEmpty() && widthOf(font, last + "…", size) > maxWidth) {
            last = last.substring(0, last.length() - 1);
        }
        lines.set(lines.size() - 1, last + "…");
        return lines;
    }

    private boolean isLatin(char c) {
        return c < 128 && Character.isLetterOrDigit(c);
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

