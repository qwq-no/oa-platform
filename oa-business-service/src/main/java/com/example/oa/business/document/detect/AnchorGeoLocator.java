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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    /** 一格里至少要能放下一行字，矮于这个的不当值区 */
    private static final float MIN_CELL_HEIGHT = 12f;
    /** 右侧留白（pt） */
    private static final float RIGHT_MARGIN = 24f;
    /** 字形包围盒判空/守卫的容差（pt）；宁可少报，也不能把有字的格子当空值格 */
    private static final float GLYPH_TOLERANCE = 1f;

    private final PdfConvertService pdfConvertService;

    /**
     * 给每个锚点补上纸面矩形；定位失败的保持为空（前端就不画框）。
     *
     * @return 成功定位的数量
     */
    /**
     * 从 PDF 几何反推锚点：找出所有"空白格子"，给每个空白格配一个标签
     * （取它左边同一行的文字，没有就取它上方的文字）。
     * <p>
     * 这条路不依赖 docx 的表格结构，所以像"嵌套表 + 标签分散"的托书也能全覆盖。
     */
    public List<DocLayoutField> detectCellAnchors(byte[] docx, String fileName) {
        List<DocLayoutField> out = new ArrayList<>();
        byte[] pdf;
        try {
            pdf = pdfConvertService.docxToPdf(docx,
                    (fileName == null ? "template" : fileName) + ".docx");
        } catch (Exception e) {
            log.warn("反推格子锚点时转 PDF 失败: {}", e.getMessage());
            return out;
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<PageText> pages = extractPages(doc);
            Set<String> seenCells = new HashSet<>();
            for (PageText page : pages) {
                List<TextLine> lines = groupLines(page.positions());
                List<GlyphBox> glyphs = glyphBoxes(page.positions());
                float pageArea = page.width() * page.height();
                for (PdfTableGridExtractor.Cell cell : page.cells()) {
                    // 太薄/太窄的格子是表格线描重留下的碎片（常见 1~11pt），
                    // 它们塞不下一行字，画成红线只会落在表头里
                    if (cell.w() < 16 || cell.h() < MIN_CELL_HEIGHT
                            || cell.w() * cell.h() > pageArea * 0.25f) {
                        continue;
                    }
                    // 空格才当值区。格子里有预印文字（KGS/CBM 这类单位）时不再瞎猜，
                    // 宁可少一个框，也不能给出一个落在表头里的错框。
                    // 判空按字形包围盒而不是文字中心点：竖排/旋转文字的中心点可能不在格内。
                    if (!isCellEmpty(cell, glyphs)) {
                        continue;
                    }
                    PdfTableGridExtractor.Cell zone = cell;
                    LabelHit labelHit = labelFor(cell, lines);
                    if (labelHit == null || labelHit.text() == null || labelHit.text().isBlank()) {
                        continue;
                    }
                    // 标签必须来自格子外（左/上）；落在候选格内部的文字说明这格不是值格
                    if (labelInsideCell(labelHit.source(), cell)) {
                        continue;
                    }
                    // 标签在上、但同一行右边已经有正文的，是左边标签列的空白片段
                    // （如"学生自主资料查询情况""开题综述"），不是值格
                    if (!labelHit.fromLeft() && hasTextRightOf(cell, glyphs)) {
                        continue;
                    }
                    // 同一个空白格只输出一条字段（表格线描重/嵌套格会产生重复矩形）
                    String cellKey = page.pageNumber() + "|"
                            + Math.round(zone.x() * 10) + "|" + Math.round(zone.y() * 10) + "|"
                            + Math.round(zone.w() * 10) + "|" + Math.round(zone.h() * 10);
                    if (!seenCells.add(cellKey)) {
                        continue;
                    }
                    String label = labelHit.text();
                    DocLayoutField field = new DocLayoutField();
                    field.setLabel(label);
                    field.setBindType(DocLayoutField.BIND_BOX);
                    field.setPage(page.pageNumber());
                    float inset = 1.5f;
                    field.setPosX(pct(zone.x() + inset, page.width()));
                    field.setPosY(pct(zone.y() + inset, page.height()));
                    field.setPosW(pct(Math.max(12f, zone.w() - inset * 2), page.width()));
                    field.setPosH(pct(Math.max(8f, zone.h() - inset * 2), page.height()));
                    float perLine = 9f * 1.35f;
                    field.setLineRows(Math.max(1, (int) Math.floor((zone.h() - 3f) / perLine)));
                    field.setFontSize(BigDecimal.valueOf(10));
                    field.setBold(0);
                    field.setAlign("LEFT");
                    field.setColor("#000000");
                    out.add(field);
                }
            }
        } catch (Exception e) {
            log.warn("反推格子锚点失败: {}", e.getMessage());
        }
        return out;
    }

    /**
     * 最终守卫：框里不能压着模板的预印文字。
     * <p>
     * 用与判空同一套 PDF 文字位置；占位符 token（{@code ${...}}）不算预印文字，
     * 历史占位符流程不受影响。转换失败或字段没有坐标时保持原样，不阻断识别。
     */
    public List<DocLayoutField> dropFieldsCoveringText(byte[] docx, List<DocLayoutField> fields, String fileName) {
        if (fields == null || fields.isEmpty()) {
            return fields == null ? List.of() : fields;
        }
        byte[] pdf;
        try {
            pdf = pdfConvertService.docxToPdf(docx,
                    (fileName == null ? "template" : fileName) + ".docx");
        } catch (Exception e) {
            log.warn("校验预印文字时转 PDF 失败，保留全部字段: {}", e.getMessage());
            return fields;
        }
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            Map<Integer, PageText> pages = new LinkedHashMap<>();
            for (PageText page : extractPages(doc)) {
                pages.put(page.pageNumber(), page);
            }
            List<DocLayoutField> kept = new ArrayList<>();
            int dropped = 0;
            for (DocLayoutField field : fields) {
                PageText page = pages.get(field.getPage() == null ? 1 : field.getPage());
                PdfTableGridExtractor.Cell rect = fieldRect(field, page);
                if (rect == null) {
                    kept.add(field);
                    continue;
                }
                if (coversPreprintedText(page, rect)) {
                    dropped++;
                    log.debug("丢弃压着预印文字的字段: {} (p{})", field.getLabel(), field.getPage());
                } else {
                    kept.add(field);
                }
            }
            if (dropped > 0) {
                log.info("预印文字守卫丢弃 {} 个字段", dropped);
            }
            return kept;
        } catch (Exception e) {
            log.warn("预印文字守卫失败，保留全部字段: {}", e.getMessage());
            return fields;
        }
    }

    private static PdfTableGridExtractor.Cell fieldRect(DocLayoutField field, PageText page) {
        if (page == null || field.getPosX() == null || field.getPosY() == null
                || field.getPosW() == null || field.getPosH() == null) {
            return null;
        }
        float x = page.width() * field.getPosX().floatValue() / 100f;
        float y = page.height() * field.getPosY().floatValue() / 100f;
        float w = page.width() * field.getPosW().floatValue() / 100f;
        float h = page.height() * field.getPosH().floatValue() / 100f;
        return new PdfTableGridExtractor.Cell(x, y, w, h);
    }

    private boolean coversPreprintedText(PageText page, PdfTableGridExtractor.Cell field) {
        boolean[] placeholder = placeholderMask(page.text());
        int offset = 0;
        for (TextPosition tp : page.positions()) {
            String unicode = tp.getUnicode();
            int len = unicode == null ? 0 : unicode.length();
            boolean inPlaceholder = false;
            for (int i = 0; i < len; i++) {
                if (offset + i < placeholder.length && placeholder[offset + i]) {
                    inPlaceholder = true;
                    break;
                }
            }
            offset += len;
            if (inPlaceholder || unicode == null || unicode.isBlank()) {
                continue;
            }
            GlyphBox glyph = glyphBox(tp);
            float overlapW = Math.min(field.x() + field.w(), glyph.x2()) - Math.max(field.x(), glyph.x1());
            float overlapH = Math.min(field.y() + field.h(), glyph.y2()) - Math.max(field.y(), glyph.y1());
            // 交集要明显大于容差才算压字：只是贴着表格线/标签边缘不算
            if (overlapW > GLYPH_TOLERANCE && overlapH > GLYPH_TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    /** 标出页面文本里 {@code ${...}} 占位符 token 的字符位置 */
    private static boolean[] placeholderMask(String text) {
        boolean[] mask = new boolean[text.length()];
        int from = 0;
        while (from < text.length()) {
            int start = text.indexOf("${", from);
            if (start < 0) {
                break;
            }
            int end = text.indexOf('}', start + 2);
            if (end < 0) {
                break;
            }
            for (int i = start; i <= end; i++) {
                mask[i] = true;
            }
            from = end + 1;
        }
        return mask;
    }

    /** 一行文字（同一基线上的若干字块） */
    private record TextLine(String text, float x1, float x2, float baseline) {
    }

    /** 标签文本及其在纸面上的来源行（用来确认标签不在候选格内部） */
    private record LabelHit(String text, TextLine source, boolean fromLeft) {
    }

    /** 字形包围盒（页顶原点，单位 pt） */
    record GlyphBox(float x1, float y1, float x2, float y2) {
        boolean intersects(PdfTableGridExtractor.Cell cell, float tolerance) {
            return x2 >= cell.x() - tolerance && x1 <= cell.x() + cell.w() + tolerance
                    && y2 >= cell.y() - tolerance && y1 <= cell.y() + cell.h() + tolerance;
        }
    }

    private List<TextLine> groupLines(List<TextPosition> positions) {
        Map<Integer, List<TextPosition>> byLine = new LinkedHashMap<>();
        for (TextPosition tp : positions) {
            if (tp.getUnicode() == null || tp.getUnicode().isBlank()) {
                continue;
            }
            byLine.computeIfAbsent(Math.round(tp.getYDirAdj() / 3f), k -> new ArrayList<>()).add(tp);
        }
        List<TextLine> lines = new ArrayList<>();
        for (List<TextPosition> group : byLine.values()) {
            group.sort(java.util.Comparator.comparingDouble(TextPosition::getXDirAdj));
            // 同一行里隔得远的字块属于不同格子，要切成段，否则标签会串成
            // "OceanVesselETD" 这种一堆格子拼在一起的怪名字
            List<TextPosition> run = new ArrayList<>();
            float lastEnd = -1;
            for (TextPosition tp : group) {
                if (!run.isEmpty() && tp.getXDirAdj() - lastEnd > 10f) {
                    lines.add(toLine(run));
                    run = new ArrayList<>();
                }
                run.add(tp);
                lastEnd = tp.getXDirAdj() + tp.getWidthDirAdj();
            }
            if (!run.isEmpty()) {
                lines.add(toLine(run));
            }
        }
        return lines;
    }

    private TextLine toLine(List<TextPosition> run) {
        StringBuilder sb = new StringBuilder();
        run.forEach(tp -> sb.append(tp.getUnicode()));
        TextPosition first = run.get(0);
        TextPosition last = run.get(run.size() - 1);
        return new TextLine(sb.toString().trim(), first.getXDirAdj(),
                last.getXDirAdj() + last.getWidthDirAdj(), first.getYDirAdj());
    }

    static boolean isCellEmpty(PdfTableGridExtractor.Cell cell, List<GlyphBox> glyphs) {
        for (GlyphBox glyph : glyphs) {
            if (glyph.intersects(cell, GLYPH_TOLERANCE)) {
                return false;
            }
        }
        return true;
    }

    /** 标签是否落在候选格内部；左/上方的标签才允许作为值格标签 */
    private boolean labelInsideCell(TextLine line, PdfTableGridExtractor.Cell cell) {
        if (line == null) {
            return false;
        }
        boolean sameRow = line.baseline() >= cell.y() - 1 && line.baseline() <= cell.y() + cell.h() + 1;
        boolean horizontalOverlap = line.x2() > cell.x() + 4 && line.x1() < cell.x() + cell.w() - 4;
        return sameRow && horizontalOverlap;
    }

    /** 同一水平行、候选格右边是否已有文字（说明左边这格是标签列的一部分） */
    private boolean hasTextRightOf(PdfTableGridExtractor.Cell cell, List<GlyphBox> glyphs) {
        for (GlyphBox glyph : glyphs) {
            if (glyph.x1() > cell.x() + cell.w() + 2
                    && glyph.y2() > cell.y() && glyph.y1() < cell.y() + cell.h()) {
                return true;
            }
        }
        return false;
    }

    /** 把页面文字转成字形包围盒（页顶原点）；竖排/旋转文字按文字矩阵方向展开 */
    static GlyphBox glyphBox(TextPosition tp) {
        float width = Math.max(0f, tp.getWidthDirAdj());
        float height = Math.max(0f, tp.getHeightDir());
        float ox = tp.getX();
        float oy = tp.getY();
        float ux = 1f;
        float uy = 0f;
        float vx = 0f;
        float vy = -1f;
        var matrix = tp.getTextMatrix();
        if (matrix != null) {
            float a = matrix.getScaleX();
            float b = matrix.getShearY();
            float c = matrix.getShearX();
            float d = matrix.getScaleY();
            float lenU = (float) Math.hypot(a, b);
            float lenV = (float) Math.hypot(c, d);
            if (lenU > 1e-4f && lenV > 1e-4f) {
                // PDF 坐标 y 向上，字形包围盒用页顶原点（y 向下），方向向量翻转 y
                ux = a / lenU;
                uy = -b / lenU;
                vx = c / lenV;
                vy = -d / lenV;
            }
        }
        float[] xs = {ox, ox + ux * width, ox + vx * height, ox + ux * width + vx * height};
        float[] ys = {oy, oy + uy * width, oy + vy * height, oy + uy * width + vy * height};
        float x1 = xs[0];
        float x2 = xs[0];
        float y1 = ys[0];
        float y2 = ys[0];
        for (int i = 1; i < xs.length; i++) {
            x1 = Math.min(x1, xs[i]);
            x2 = Math.max(x2, xs[i]);
            y1 = Math.min(y1, ys[i]);
            y2 = Math.max(y2, ys[i]);
        }
        return new GlyphBox(x1, y1, x2, y2);
    }

    private static List<GlyphBox> glyphBoxes(List<TextPosition> positions) {
        List<GlyphBox> boxes = new ArrayList<>();
        for (TextPosition tp : positions) {
            if (tp.getUnicode() == null || tp.getUnicode().isBlank()) {
                continue;
            }
            boxes.add(glyphBox(tp));
        }
        return boxes;
    }

    /**
     * 空白格的标签：优先同一行左边最近的文字；
     * 其次看上方——多行表头（"Ocean Vessel" 换行写 "(船名)"）要把 2~3 行拼起来。
     */
    private LabelHit labelFor(PdfTableGridExtractor.Cell cell, List<TextLine> lines) {
        TextLine left = null;
        for (TextLine line : lines) {
            boolean sameRow = line.baseline() >= cell.y() - 2 && line.baseline() <= cell.y() + cell.h() + 2;
            if (sameRow && line.x2() <= cell.x() + 4 && line.x2() > cell.x() - 200) {
                if (left == null || line.x2() > left.x2()) {
                    left = line;
                }
            }
        }
        if (left != null) {
            String text = cleanLabel(left.text());
            if (text != null) {
                return new LabelHit(text, left, true);
            }
        }

        // 上方多行表头：先取离格子最近的那行，然后只向上合并"与它左对齐"的行。
        // 不能把所有横向重叠的行都拼进来，否则邻列的文字会串在一起。
        List<TextLine> above = new ArrayList<>();
        for (TextLine line : lines) {
            if (line.baseline() >= cell.y() + 2) {
                continue;
            }
            float gap = cell.y() - line.baseline();
            if (gap > cell.h() * 2 + 60) {
                continue;
            }
            float overlap = Math.min(line.x2(), cell.x() + cell.w()) - Math.max(line.x1(), cell.x());
            if (overlap < Math.min(cell.w(), line.x2() - line.x1()) * 0.3f) {
                continue;
            }
            above.add(line);
        }
        if (above.isEmpty()) {
            return null;
        }
        above.sort(java.util.Comparator.comparingDouble(TextLine::baseline).reversed());
        TextLine nearest = above.get(0);
        StringBuilder sb = new StringBuilder(nearest.text());
        float cursorBaseline = nearest.baseline();
        float anchorX1 = nearest.x1();
        for (int i = 1; i < above.size() && sb.length() < 24; i++) {
            TextLine line = above.get(i);
            if (cursorBaseline - line.baseline() > 26f) {
                break;
            }
            // 必须和已合并的部分左对齐，才算同一列的续行
            if (Math.abs(line.x1() - anchorX1) > 24f) {
                continue;
            }
            sb.insert(0, line.text().trim() + " ");
            cursorBaseline = line.baseline();
        }
        String text = cleanLabel(sb.toString());
        return text == null ? null : new LabelHit(text, nearest, false);
    }

    /** 标签清洗：去尾部冒号、限长 */
    private String cleanLabel(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.replaceAll("[:：\\s]+$", "").trim();
        if (text.isEmpty() || text.length() > 28) {
            return null;
        }
        return text;
    }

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

        // 同行右侧最近的格子
        PdfTableGridExtractor.Cell rightCell = null;
        for (PdfTableGridExtractor.Cell c : usable) {
            if (c.x() < labelEndX - 2 || !fitsLine(c, lineHeight)) {
                continue;
            }
            boolean sameRow = baseline >= c.y() - 2 && baseline <= c.y() + c.h() + 2;
            if (!sameRow) {
                continue;
            }
            if (rightCell == null || c.x() < rightCell.x()) {
                rightCell = c;
            }
        }

        // 标签右侧同一行还有没有别的文字：有就说明值在本格（"电话：021-xxx"）
        boolean textInSameCell = nextTextX != Float.MAX_VALUE
                && (labelCell == null || nextTextX < labelCell.x() + labelCell.w() - 2);

        if (textInSameCell) {
            float right = nextTextX - GAP;
            float width = Math.max(MIN_WIDTH, right - labelEndX - GAP);
            float h = Math.max(lineHeight * 1.6f, 10f);
            return new PdfTableGridExtractor.Cell(labelEndX + GAP, baseline - lineHeight, width, h);
        }

        // 判空：字形包围盒与格子相交就算有字（值应该填在真正空白的格子里）
        List<GlyphBox> glyphs = glyphBoxes(page.positions());

        // 表格的常规形态是"标签列 | 值列"：优先用右边那个空格子
        if (rightCell != null && labelCell != null
                && rightCell.x() >= labelCell.x() + labelCell.w() - 6
                && isCellEmpty(rightCell, glyphs)) {
            return rightCell;
        }
        if (rightCell != null && labelCell == null) {
            return rightCell;
        }

        // 纵向形态：标签在上、值在下。
        // 只对"标签格本身只有一两行高"生效，否则会从大容器格一路找到页面底部。
        boolean headerLike = labelCell != null && labelCell.h() <= lineHeight * 3.5f;
        if (headerLike) {
            // 先找正下方干净的格子；表头与数据行之间的薄片格不算
            PdfTableGridExtractor.Cell empty = findCellBelow(usable, labelCell, glyphs, lineHeight, true, true);
            if (empty != null) {
                return empty;
            }
            // 数值行常常预印了单位（KGS、CBM、N/M），整行判非空；
            // 但这类文字只占中间一小段，左边还留着能写数的空白
            PdfTableGridExtractor.Cell typed = findCellBelow(usable, labelCell, glyphs, lineHeight, false, false);
            if (typed != null) {
                PdfTableGridExtractor.Cell free = freeLeftPart(typed, glyphs);
                return free != null ? free : typed;
            }
        }

        // 没有右邻/下邻空格：退回"本格子剩下的部分"，并且只在当前这一行里取
        if (labelCell != null && labelCell.x() + labelCell.w() - labelEndX > 40) {
            float right = Math.min(labelCell.x() + labelCell.w(), page.width() * 0.45f + labelEndX);
            float width = Math.max(MIN_WIDTH, right - labelEndX - GAP);
            float h = Math.max(lineHeight * 1.6f, 10f);
            return new PdfTableGridExtractor.Cell(labelEndX + GAP, baseline - lineHeight, width, h);
        }
        return rightCell;
    }

    /**
     * 标签格正下方、横向基本对齐的格子。
     *
     * @param requireEmpty 只要空格
     * @param healthyOnly  只认高度像正常一行的格子（排除线描重留下的 10pt 薄片）
     */
    private PdfTableGridExtractor.Cell findCellBelow(List<PdfTableGridExtractor.Cell> cells,
                                                      PdfTableGridExtractor.Cell labelCell,
                                                      List<GlyphBox> glyphs,
                                                      float lineHeight,
                                                      boolean requireEmpty,
                                                      boolean healthyOnly) {
        PdfTableGridExtractor.Cell best = null;
        PdfTableGridExtractor.Cell healthy = null;
        float labelBottom = labelCell.y() + labelCell.h();
        float healthyMin = Math.max(12f, lineHeight * 1.3f);
        for (PdfTableGridExtractor.Cell c : cells) {
            // 必须是紧挨着的下一格，隔太远说明不是"标签下方的值区"
            if (c.y() < labelBottom - 4 || c.y() - labelBottom > labelCell.h() * 3f + 6) {
                continue;
            }
            if (!fitsLine(c, lineHeight)) {
                continue;
            }
            // 横向要基本对齐（允许少量误差）
            float overlap = Math.min(labelCell.x() + labelCell.w(), c.x() + c.w()) - Math.max(labelCell.x(), c.x());
            if (overlap < labelCell.w() * 0.6f) {
                continue;
            }
            if (requireEmpty && !isCellEmpty(c, glyphs)) {
                continue;
            }
            if (best == null || c.y() < best.y()) {
                best = c;
            }
            // 表头和数据行之间常夹着一条 10pt 左右的"薄片"（线描重留下的缝），
            // 它比正常行矮一截，优先挑高度正常的那一格
            if (c.h() >= healthyMin && (healthy == null || c.y() < healthy.y())) {
                healthy = c;
            }
        }
        if (healthyOnly) {
            return healthy;
        }
        return healthy != null ? healthy : best;
    }

    /** 值格至少要能放下一行字：同一根线描两遍会产生 1~2pt 的薄片格，选中就画到表头里了 */
    private boolean fitsLine(PdfTableGridExtractor.Cell c, float lineHeight) {
        return c.h() >= Math.max(10f, lineHeight * 1.15f);
    }

    /**
     * 格子里已经印了字（如 KGS）时，取文字左边空出来的那块。
     * 宽度不够就返回 null，由调用方决定退路。
     */
    private PdfTableGridExtractor.Cell freeLeftPart(PdfTableGridExtractor.Cell cell, List<GlyphBox> glyphs) {
        float textLeft = Float.MAX_VALUE;
        for (GlyphBox glyph : glyphs) {
            if (!glyph.intersects(cell, GLYPH_TOLERANCE)) {
                continue;
            }
            textLeft = Math.min(textLeft, glyph.x1());
        }
        if (textLeft == Float.MAX_VALUE) {
            return null;
        }
        float width = textLeft - GAP - (cell.x() + 1.5f);
        if (width < MIN_WIDTH) {
            return null;
        }
        return new PdfTableGridExtractor.Cell(cell.x() + 1.5f, cell.y(), width, cell.h());
    }

    /** 标签右侧到右边界作为值区域；转成百分比 */
    private void applyRect(DocLayoutField field, Hit hit) {
        // 有单元格就用单元格的精确矩形，边界直接贴表格线
        if (hit.valueCell() != null && hit.valueCell().w() > 12 && hit.valueCell().h() > 6) {
            PdfTableGridExtractor.Cell c = hit.valueCell();
            float inset = 1.5f;
            float top = c.y() + inset;
            float height = c.h() - inset * 2;
            // 标签和值在同一个格子里时（Shipper、Notify Party 这种大格），
            // 框不能从格子顶端开始，否则值会盖住标签那一行
            boolean labelInside = c.contains(hit.labelStartX(), hit.labelTop() + 2f);
            float labelBottom = hit.labelTop() + hit.lineHeight();
            if (labelInside && top < labelBottom) {
                float shifted = labelBottom + 1f;
                float left = c.y() + c.h() - inset - shifted;
                if (left >= Math.max(10f, hit.lineHeight())) {
                    top = shifted;
                    height = left;
                }
            }
            field.setPage(hit.pageNumber());
            field.setPosX(pct(c.x() + inset, hit.pageWidth()));
            field.setPosY(pct(top, hit.pageHeight()));
            field.setPosW(pct(Math.max(12f, c.w() - inset * 2), hit.pageWidth()));
            field.setPosH(pct(Math.max(8f, height), hit.pageHeight()));
            // 行数按格子高度给足：框有多大就能写多少行，值长了自动换行
            float perLine = Math.max(9f, hit.lineHeight() * 1.35f);
            field.setLineRows(Math.max(1, (int) Math.floor((height - 3f) / perLine)));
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
