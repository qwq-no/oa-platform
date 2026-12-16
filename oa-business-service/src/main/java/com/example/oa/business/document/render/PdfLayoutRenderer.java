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

    /** 行首禁则：收尾/点号/后引号不能出现在一行开头 */
    private static final String NO_LINE_START = "，。、；：！？）》】」』”’…·%";
    /** 行尾禁则：开头符不能留在一行末尾 */
    private static final String NO_LINE_END = "（《【「『“‘";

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
        float blockHeight = lineHeight * lines.size();
        // 一行高的小框：标签在单元格里是居中排的，值跟着框高的 60% 落基线才对得齐；
        // 高格子（Shipper 那种大块）从顶部开始写，和 docx 规则一致
        float firstBaseline;
        if (h <= size * 1.6f) {
            firstBaseline = y + h * 0.4f;
        } else {
            firstBaseline = y + h - size;
        }

        Color color = parseColor(box.getColor());
        try (PDPageContentStream cs = new PDPageContentStream(
                doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
            // 框就是"这块归我"：先盖后写，底稿里预印的单位/旧值一律挡掉
            cs.setNonStrokingColor(Color.WHITE);
            cs.addRect(x, y, w, h);
            cs.fill();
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

    /**
     * 按宽度贪心折行：中文按字断，西文尽量在空格处断；
     * 同时应用标点禁则——收尾标点不落行首（必要时允许轻微超宽带回上一行），
     * 开头符不落行尾（挪到下一行）。
     */
    List<String> wrap(PDFont font, String text, float size, float maxWidth, int limit) {
        List<String> lines = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            String remaining = paragraph;
            while (true) {
                int fit = fitLength(font, remaining, size, maxWidth);
                if (fit >= remaining.length()) {
                    lines.add(remaining);
                    if (lines.size() > limit) {
                        return lines;
                    }
                    break;
                }
                int cut = fit;
                // 西文：尽量在空格后断，把整词挪到下一行
                if (isLatin(remaining.charAt(cut))) {
                    int space = remaining.substring(0, cut + 1).lastIndexOf(' ');
                    if (space > 0) {
                        cut = space + 1;
                    }
                }
                // 行尾禁则：开头符不留在行尾
                while (cut > 1 && NO_LINE_END.indexOf(remaining.charAt(cut - 1)) >= 0) {
                    cut--;
                }
                // 行首禁则：收尾标点跟着上一行走（允许轻微超宽），不甩到下一行开头
                while (cut < remaining.length() && NO_LINE_START.indexOf(remaining.charAt(cut)) >= 0) {
                    cut++;
                }
                lines.add(remaining.substring(0, cut).stripTrailing());
                if (lines.size() > limit) {
                    return lines;
                }
                if (cut >= remaining.length()) {
                    // 收尾标点被带回后正好吃完整段，不能再多补一个空行
                    break;
                }
                remaining = remaining.substring(cut);
            }
        }
        return lines;
    }

    /** 返回不超过 maxWidth 的最长前缀长度（至少 1，避免空行）；全部放得下返回文本长度 */
    private int fitLength(PDFont font, String text, float size, float maxWidth) {
        int length = text.length();
        for (int i = 1; i < length; i++) {
            if (widthOf(font, text.substring(0, i + 1), size) > maxWidth) {
                return i;
            }
        }
        return length;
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

