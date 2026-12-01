package com.example.oa.business.document.detect;

import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.service.PdfConvertService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把锚点的"标签"在纸面上的位置反查出来，填成百分比矩形。
 * <p>
 * docx 里只有段落/字符位置，没有纸面坐标。做法是把底稿转一次 PDF，再按字形位置找标签：
 * 锚点矩形 = 标签右边界往右延伸，高度取一行。**初值允许不准，用户会拖**，
 * 所以这里只求"大致对位"，不追求像素级。
 * <p>
 * 同名标签按出现顺序配对：第 3 个"日期"锚点对 PDF 里第 3 次出现的"日期"。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnchorGeoLocator {

    /** 标签与值的间距（pt） */
    private static final float GAP = 4f;
    /** 值区域默认宽度上限：页宽的 28% */
    private static final float MAX_WIDTH_RATIO = 0.28f;
    /** 宽度下限（pt），太窄的框没法看 */
    private static final float MIN_WIDTH = 24f;
    /** 右侧留白（pt） */
    private static final float RIGHT_MARGIN = 24f;

    private final PdfConvertService pdfConvertService;

    /**
     * 给每个锚点补上纸面矩形；定位失败的保持为空（前端就不画框）。
     *
     * @return 成功定位的数量
     */
    public int locate(byte[] docx, List<DocLayoutField> fields, String fileName) {
        List<DocLayoutField> targets = fields.stream()
                .filter(f -> f.getLabel() != null && !f.getLabel().isBlank())
                .toList();
        if (targets.isEmpty()) {
            return 0;
        }

        byte[] pdf;
        try {
            pdf = pdfConvertService.docxToPdf(docx,
                    (fileName == null ? "template" : fileName) + ".docx");
        } catch (Exception e) {
            log.warn("模板转 PDF 失败，锚点没有纸面坐标: {}", e.getMessage());
            return 0;
        }

        int located = 0;
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<PageText> pages = extractPages(doc);
            // 同名标签按出现顺序排队
            Map<String, Integer> used = new LinkedHashMap<>();
            for (DocLayoutField field : targets) {
                String key = normalize(field.getLabel());
                int occurrence = used.getOrDefault(key, 0);
                Hit hit = find(pages, key, occurrence);
                if (hit == null) {
                    continue;
                }
                used.put(key, occurrence + 1);
                applyRect(field, hit);
                located++;
            }
        } catch (Exception e) {
            log.warn("坐标反查失败: {}", e.getMessage());
        }
        return located;
    }

    private record PageText(int pageNumber, float width, float height,
                            List<TextPosition> positions, String text,
                            List<PdfTableGridExtractor.Cell> cells) {
    }

    private record Hit(int pageNumber, float pageWidth, float pageHeight,
                       float labelStartX, float labelEndX, float labelTop, float lineHeight,
                       float nextTextX, PdfTableGridExtractor.Cell valueCell) {
    }

    private List<PageText> extractPages(PDDocument doc) throws Exception {
        List<PageText> pages = new ArrayList<>();
        // 先把每页的表格格子算出来：后面按"标签所在格 / 右边那个格"精确取值区域
        Map<Integer, List<PdfTableGridExtractor.Cell>> cellsByPage = new LinkedHashMap<>();
        for (PdfTableGridExtractor.PageGrid grid : new PdfTableGridExtractor().analyze(doc)) {
            cellsByPage.put(grid.page(), grid.cells());
        }
        for (int i = 0; i < doc.getNumberOfPages(); i++) {
            List<TextPosition> collected = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    collected.addAll(positions);
                }
            };
            stripper.setSortByPosition(true);
            stripper.setStartPage(i + 1);
            stripper.setEndPage(i + 1);
            stripper.getText(doc);

            StringBuilder sb = new StringBuilder();
            for (TextPosition tp : collected) {
                sb.append(tp.getUnicode());
            }
            PDPage page = doc.getPage(i);
            PDRectangle box = page.getMediaBox();
            pages.add(new PageText(i + 1, box.getWidth(), box.getHeight(), collected,
                    sb.toString(), cellsByPage.getOrDefault(i + 1, List.of())));
        }
        return pages;
    }

    /** 在页面文本里找标签；先按原文找，找不到再去掉空白找 */
    private Hit find(List<PageText> pages, String label, int occurrence) {
        int seen = 0;
        for (PageText page : pages) {
            int from = 0;
            while (true) {
                int at = page.text().indexOf(label, from);
                if (at < 0) {
                    break;
                }
                if (seen == occurrence) {
                    return toHit(page, at, at + label.length());
                }
                seen++;
                from = at + 1;
            }
        }

        // 原文匹配不上：去掉空白再试（PDF 里可能多出空格，或标签跨行被拆开）
        String compactLabel = label.replaceAll("\\s+", "");
        if (compactLabel.isEmpty()) {
            return null;
        }
        seen = 0;
        for (PageText page : pages) {
            String compact = page.text().replaceAll("\\s+", "");
            int from = 0;
            while (true) {
                int at = compact.indexOf(compactLabel, from);
                if (at < 0) {
                    break;
                }
                if (seen == occurrence) {
                    int[] map = compactIndexMap(page.text());
                    int startPos = at < map.length ? map[at] : -1;
                    int endPos = at + compactLabel.length() - 1 < map.length
                            ? map[at + compactLabel.length() - 1] : -1;
                    if (startPos < 0 || endPos < 0) {
                        return null;
                    }
                    return toHit(page, startPos, endPos + 1);
                }
                seen++;
                from = at + 1;
            }
        }
        return null;
    }

    /** 去空白后的第 k 个字符对应原文的第几个字符 */
    private int[] compactIndexMap(String text) {
        List<Integer> keep = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                keep.add(i);
            }
        }
        int[] map = new int[keep.size()];
        for (int i = 0; i < keep.size(); i++) {
            map[i] = keep.get(i);
        }
        return map;
    }

    private Hit toHit(PageText page, int start, int end) {
        List<TextPosition> positions = page.positions();
        if (start < 0 || end > positions.size() || start >= end) {
            return null;
        }
        TextPosition first = positions.get(start);
        TextPosition last = positions.get(end - 1);
        float labelStartX = first.getXDirAdj();
        float labelEndX = last.getXDirAdj() + last.getWidthDirAdj();
        float height = Math.max(first.getHeightDir(), last.getHeightDir());
        // getYDirAdj 是"从页顶往下"的基线位置，减一个行高得到文字顶部
        float top = Math.max(0, first.getYDirAdj() - height);

        // 同一行右侧最近的文字：值区域到它之前就停，这样框不会伸进别的格子。
        // 离得很近（<20pt）的多半还是标签自己的尾巴（冒号、半个字），不当成邻居。
        float baseline = first.getYDirAdj();
        float nearestRight = Float.MAX_VALUE;
        for (int i = end; i < positions.size(); i++) {
            TextPosition tp = positions.get(i);
            if (Math.abs(tp.getYDirAdj() - baseline) > height * 0.6f) {
                continue;
            }
            float x = tp.getXDirAdj();
            if (x > labelEndX + 20f) {
                nearestRight = x;
                break;
            }
        }
        // 有表格线时优先用"标签格右边那个空格子的精确矩形"
        PdfTableGridExtractor.Cell valueCell = findValueCell(page, labelStartX, labelEndX, baseline, height, nearestRight);
        return new Hit(page.pageNumber(), page.width(), page.height(),
                labelStartX, labelEndX, top, height, nearestRight, valueCell);
    }

    /**
     * 找值区域所在的单元格：标签中心落在哪个格子，就往右找一个同行的空/相邻格子。
     * 找不到就返回 null，由调用方退回"按文字间距估"的老办法。
     */
    private PdfTableGridExtractor.Cell findValueCell(PageText page, float labelStartX, float labelEndX,
                                                      float baseline, float lineHeight, float nextTextX) {
        List<PdfTableGridExtractor.Cell> cells = page.cells();
        if (cells == null || cells.isEmpty()) {
            return null;
        }
        // 页面外框本身也会被识别成一个"大格子"，这种不能当值区域
        float pageArea = page.width() * page.height();
        List<PdfTableGridExtractor.Cell> usable = new ArrayList<>();
        for (PdfTableGridExtractor.Cell c : cells) {
            if (c.w() * c.h() < pageArea * 0.25f) {
                usable.add(c);
            }
        }
        if (usable.isEmpty()) {
            return null;
        }

        float cx = (labelStartX + labelEndX) / 2;
        // 标签可能同时落在嵌套的几层格子里，取面积最小的那个才是"它自己的格"
        PdfTableGridExtractor.Cell labelCell = null;
        for (PdfTableGridExtractor.Cell c : usable) {
            if (c.contains(cx, baseline) && (labelCell == null || c.w() * c.h() < labelCell.w() * labelCell.h())) {
                labelCell = c;
            }
        }
        // 标签在自己格子的左边、右边还有空间：这个格子本身就是填写区，
        // 但只在"这一行"里取：高度按行高，右边界不超过同行下一个字
        if (labelCell != null && labelCell.x() + labelCell.w() - labelEndX > 40) {
            float right = Math.min(labelCell.x() + labelCell.w(), page.width() * 0.45f + labelEndX);
            if (nextTextX != Float.MAX_VALUE) {
                right = Math.min(right, nextTextX - GAP);
            }
            float width = Math.max(MIN_WIDTH, right - labelEndX - GAP);
            float h = Math.max(lineHeight * 1.6f, 10f);
            float top = baseline - lineHeight;
            return new PdfTableGridExtractor.Cell(labelEndX + GAP, top, width, h);
        }
        // 否则找同行右侧最近的格子（高度要跟标签所在行有交叠）
        PdfTableGridExtractor.Cell best = null;
        for (PdfTableGridExtractor.Cell c : usable) {
            if (c.x() < labelEndX - 2) {
                continue;
            }
            boolean sameRow = baseline >= c.y() - 2 && baseline <= c.y() + c.h() + 2;
            if (!sameRow) {
                continue;
            }
            if (best == null || c.x() < best.x()) {
                best = c;
            }
        }
        return best;
    }

    /** 标签右侧到右边界作为值区域；转成百分比 */
    private void applyRect(DocLayoutField field, Hit hit) {
        // 有单元格就用单元格的精确矩形，边界直接贴表格线
        if (hit.valueCell() != null && hit.valueCell().w() > 12 && hit.valueCell().h() > 6) {
            PdfTableGridExtractor.Cell c = hit.valueCell();
            float inset = 1.5f;
            field.setPage(hit.pageNumber());
            field.setPosX(pct(c.x() + inset, hit.pageWidth()));
            field.setPosY(pct(c.y() + inset, hit.pageHeight()));
            field.setPosW(pct(Math.max(12f, c.w() - inset * 2), hit.pageWidth()));
            field.setPosH(pct(Math.max(8f, c.h() - inset * 2), hit.pageHeight()));
            return;
        }
        float x = hit.labelEndX() + GAP;
        // 优先量到同行下一个字之前，量不到才退回到右边界
        float limit = hit.nextTextX() != Float.MAX_VALUE
                ? Math.min(hit.nextTextX() - GAP, hit.pageWidth() - RIGHT_MARGIN)
                : hit.pageWidth() - RIGHT_MARGIN;
        float width = Math.min(limit - x, hit.pageWidth() * MAX_WIDTH_RATIO);
        if (width < MIN_WIDTH) {
            width = MIN_WIDTH;
        }
        // 高度贴住文字本身：之前给到 1.4 倍，行距紧的时候相邻框会叠在一起
        float height = Math.max(hit.lineHeight() * 1.15f, 9f);

        field.setPage(hit.pageNumber());
        field.setPosX(pct(x, hit.pageWidth()));
        field.setPosY(pct(hit.labelTop(), hit.pageHeight()));
        field.setPosW(pct(width, hit.pageWidth()));
        field.setPosH(pct(height, hit.pageHeight()));
    }

    private BigDecimal pct(float value, float total) {
        float ratio = total <= 0 ? 0 : value / total * 100f;
        float clamped = Math.max(0f, Math.min(100f, ratio));
        return BigDecimal.valueOf(clamped).setScale(2, RoundingMode.HALF_UP);
    }

    private String normalize(String label) {
        return label.replace('\u00a0', ' ').trim();
    }
}
