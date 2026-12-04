package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.detect.AnchorGeoLocator;
import com.example.oa.business.document.detect.BlankAnchorScanner;
import com.example.oa.business.document.extract.DirectionResolver;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模板字段自动识别（纯规则，不调用模型）。
 * <p>
 * 建模板是低频操作，用规则足够，也避免每次上传模板都产生 API 费用。
 * 识别三件事：
 * <ol>
 *   <li>单元格里的 <code>${xxx}</code> 占位符 —— 直接取字段键；</li>
 *   <li>"标签 | 空值格" 的成对结构 —— 标签匹配字段字典，值格作为落点；</li>
 *   <li>落点格的样式（字号/加粗/对齐/颜色/字体）—— 作为该字段的默认样式。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateDetectService {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]{1,64})}");
    private static final int LABEL_MAX_LEN = 24;

    private final DocGridParser gridParser;
    private final BlankAnchorScanner anchorScanner;
    private final AnchorGeoLocator geoLocator;
    private final FileStorageService fileStorageService;
    private final TemplateService templateService;
    private final DocFieldDictMapper fieldDictMapper;
    private final ObjectMapper objectMapper;
    private final AiKeySuggester aiKeySuggester;

    public List<DocLayoutField> detect(Long templateId) throws Exception {
        DocTemplate template = templateService.require(templateId);
        DocFile file = fileStorageService.require(template.getDocxFileId());
        Map<String, String> labelToKey = loadLabelIndex(templateId);

        byte[] bytes;
        try (InputStream in = Files.newInputStream(fileStorageService.pathOf(file))) {
            bytes = in.readAllBytes();
        }

        List<DocLayoutField> result = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(new java.io.ByteArrayInputStream(bytes))) {
            List<GridTable> tables = gridParser.parse(new java.io.ByteArrayInputStream(bytes));
            for (GridTable table : tables) {
                Map<String, XWPFTableCell> cells = mapCells(doc, table.getIndex());
                detectInTable(table, cells, labelToKey, result);
            }
            // 表格外的段落：下划线、连续空白、"标签：" 三种形态都收
            detectInParagraphs(doc, labelToKey, result);
        }

        // 反查纸面坐标：预览上要画框就得有百分比，失败不影响识别结果
        try {
            int located = geoLocator.locate(bytes, result, template.getName());
            log.info("模板 {} 有 {} 个锚点定位到纸面", templateId, located);
        } catch (Exception e) {
            log.warn("坐标反查异常，锚点将没有纸面位置: {}", e.getMessage());
        }

        // 再从几何反推一批：所有空白格子 + 它们左边/上方的标签。
        // 这条不依赖 docx 表格结构，嵌套表、标签分散的表单也能覆盖。
        try {
            List<DocLayoutField> fromCells = geoLocator.detectCellAnchors(bytes, template.getName());
            java.util.Set<String> existing = new java.util.HashSet<>();
            for (DocLayoutField f : result) {
                if (f.getLabel() != null) {
                    existing.add(DirectionResolver.normalizeLabel(f.getLabel()));
                }
            }
            int added = 0;
            for (DocLayoutField f : fromCells) {
                if (f.getLabel() == null || existing.contains(DirectionResolver.normalizeLabel(f.getLabel()))) {
                    continue;
                }
                // 用字典给字段键兜底
                f.setLabel(cleanDetectedLabel(f.getLabel()));
                String key = keyOf(labelToKey, f.getLabel());
                f.setFieldKey(key);
                f.setContentTemplate(key == null ? null : "${" + key + "}");
                result.add(f);
                existing.add(DirectionResolver.normalizeLabel(f.getLabel()));
                added++;
            }
            log.info("模板 {} 从空白格子反推出 {} 个锚点", templateId, added);
        } catch (Exception e) {
            log.warn("格子反推锚点失败: {}", e.getMessage());
        }

        // 统一成坐标锚点（红线）：位置由预览里的百分比决定，生成时按坐标绘制。
        // 但"有坐标"是 BOX 的前提：反查不到纸面位置的锚点如果还标 BOX，
        // 前端会画出一个 (null,null) 的框。拿不到坐标时按结构退回 TEXT/CELL。
        for (DocLayoutField f : result) {
            f.setLabel(cleanDetectedLabel(f.getLabel()));
            boolean hasBox = f.getPosX() != null && f.getPosY() != null
                    && f.getPosW() != null && f.getPosH() != null;
            if (hasBox) {
                f.setBindType(DocLayoutField.BIND_BOX);
            } else {
                // 拿不到纸面位置：退回结构绑定，不参与画布渲染。
                // 本来这里应该是 TEXT（字符区间写回），但库里的
                // ck_doc_layout_field_bind 只允许 CELL/BOX（sql/10-layout-field.sql），
                // 本批要求零迁移，所以退到 CELL；这类锚点仍带 charStart/charLen，
                // 等允许 TEXT 的迁移落地后再切回去。
                f.setBindType(DocLayoutField.BIND_CELL);
            }
            if (f.getLineRows() == null || f.getLineRows() < 1) {
                f.setLineRows(1);
            }
            if (f.getPage() == null) {
                f.setPage(1);
            }
            // 命中字典才有键；未命中时键为空、标签原样带出（英文键由后续模型生成）
            f.setDictMatched(f.getFieldKey() != null && !f.getFieldKey().isBlank());
            f.setAiSuggested(Boolean.FALSE);
        }

        // 字典没命中的标签批量问一次模型拿英文键；模型不可用时静默跳过（B23）
        applyAiSuggestions(result);

        // 按"页面 → 从上到下 → 从左到右"排序：编号要和人在纸上读的顺序一致，
        // 否则会出现 8 在左上、9 在右下这种乱序
        result.sort(java.util.Comparator
                .comparingInt((DocLayoutField f) -> f.getPage() == null ? 1 : f.getPage())
                .thenComparingDouble(f -> f.getPosY() == null ? 0d : f.getPosY().doubleValue())
                .thenComparingDouble(f -> f.getPosX() == null ? 0d : f.getPosX().doubleValue()));
        log.info("模板 {} 自动识别出 {} 个锚点", templateId, result.size());
        return result;
    }

    /**
     * 给字典没命中的标签补英文键（B23）。
     * <p>
     * 只送 {@code fieldKey} 为空的标签、按标签去重后**一次批量**送出；命中字典的条目不送，
     * 省一次模型调用。任何异常都只记 warn：识别结果照常返回，只是没有键。
     * 建议的键是本批的瞬时结果（{@code aiSuggested=true}），不写字典。
     */
    private void applyAiSuggestions(List<DocLayoutField> result) {
        List<String> labels = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (DocLayoutField f : result) {
            if (f.getFieldKey() != null && !f.getFieldKey().isBlank()) {
                continue;
            }
            String label = f.getLabel();
            if (label == null || label.isBlank()) {
                continue;
            }
            if (seen.add(DirectionResolver.normalizeLabel(label))) {
                labels.add(label);
            }
        }
        if (labels.isEmpty()) {
            log.info("没有待生成英文键的标签，跳过模型建议");
            return;
        }

        Map<String, String> suggestions;
        try {
            suggestions = aiKeySuggester.suggest(labels);
        } catch (Exception e) {
            // 模型不可用必须降级：整页识别不能因为拿不到键就失败
            log.warn("英文键建议失败，识别结果保持不变（{} 个标签没有键）: {}", labels.size(), e.getMessage());
            return;
        }
        if (suggestions == null || suggestions.isEmpty()) {
            log.info("模型没有给出可用英文键（{} 个候选标签），保持键为空", labels.size());
            return;
        }

        int applied = 0;
        for (DocLayoutField f : result) {
            if (f.getFieldKey() != null && !f.getFieldKey().isBlank()) {
                continue;
            }
            String key = suggestions.get(f.getLabel());
            if (key == null || key.isBlank()) {
                continue;
            }
            f.setFieldKey(key);
            f.setAiSuggested(Boolean.TRUE);
            // 与字典命中的条目保持同一口径：有了键就补上占位模板，否则生成时没有落点
            if (f.getContentTemplate() == null || f.getContentTemplate().isBlank()) {
                f.setContentTemplate("${" + key + "}");
            }
            applied++;
        }
        log.info("英文键建议：候选标签 {} 个，采纳并写入 {} 个字段", labels.size(), applied);
    }

    /**
     * 正文段落锚点。
     * <p>
     * 字段名在字典里查得到就带上 {@code field_key}，查不到也保留这条绑定——
     * 位置上确实要填东西，让人在设置页指定字段，比"什么都不显示"有用。
     */
    private void detectInParagraphs(XWPFDocument doc, Map<String, String> labelToKey,
                                    List<DocLayoutField> result) {
        List<XWPFParagraph> bodyParagraphs = new ArrayList<>();
        for (org.apache.poi.xwpf.usermodel.IBodyElement element : doc.getBodyElements()) {
            if (element instanceof XWPFParagraph p) {
                bodyParagraphs.add(p);
            }
        }

        for (BlankAnchorScanner.Candidate anchor : anchorScanner.scan(doc)) {
            String label = anchor.hasLabel() ? cleanDetectedLabel(anchor.label()) : null;
            String key = label == null ? null
                    : keyOf(labelToKey, label);

            DocLayoutField field = new DocLayoutField();
            field.setFieldKey(key);
            field.setLabel(label);
            field.setBindType(DocLayoutField.BIND_TEXT);
            // 正文段落 t=-1；单元格内的锚点带上表格行列，写回时按单元格处理
            field.setT(anchor.tableIndex());
            field.setR(anchor.row() >= 0 ? anchor.row() : anchor.paragraphIndex());
            field.setC(anchor.col() >= 0 ? anchor.col() : null);
            field.setCharStart(anchor.charStart());
            field.setCharLen(anchor.charLen());
            field.setContentTemplate(key == null ? null : "${" + key + "}");
            field.setFontSize(BigDecimal.valueOf(12));
            field.setBold(0);
            field.setAlign("LEFT");
            field.setColor("#000000");
            field.setPage(1);

            // 沿用锚点位置上那个 run 的样式，填进去的字才和模板一致（仅正文段落取得到）
            if (anchor.tableIndex() < 0 && anchor.paragraphIndex() >= 0
                    && anchor.paragraphIndex() < bodyParagraphs.size()) {
                applyStyleFromRun(bodyParagraphs.get(anchor.paragraphIndex()), anchor.charStart(), field);
            }
            result.add(field);
        }
    }

    /** 取锚点所在 run 的字号/加粗/字体/颜色作为默认样式 */
    private void applyStyleFromRun(XWPFParagraph paragraph, int charStart, DocLayoutField field) {
        int pos = 0;
        for (XWPFRun run : paragraph.getRuns()) {
            String text = run.text();
            int end = pos + (text == null ? 0 : text.length());
            if (charStart <= end) {
                if (run.getFontSizeAsDouble() != null && run.getFontSizeAsDouble() > 0) {
                    field.setFontSize(BigDecimal.valueOf(run.getFontSizeAsDouble()));
                }
                field.setBold(run.isBold() ? 1 : 0);
                if (run.getFontFamily() != null && !run.getFontFamily().isBlank()) {
                    field.setFontFamily(run.getFontFamily());
                }
                if (run.getColor() != null && !run.getColor().isBlank()) {
                    field.setColor("#" + run.getColor());
                }
                return;
            }
            pos = end;
        }
    }

    private void detectInTable(GridTable table, Map<String, XWPFTableCell> cells,
                               Map<String, String> labelToKey, List<DocLayoutField> result) {
        for (GridCell cell : table.getCells()) {
            if (!cell.hasText()) {
                continue;
            }

            // 1) 单元格内直接写 ${xxx}
            Matcher m = PLACEHOLDER.matcher(cell.getText());
            if (m.find()) {
                String key = m.group(1).trim();
                result.add(build(table.getIndex(), cell, key, key,
                        cell.getText().replaceAll("\\$\\{[^}]+}", java.util.regex.Matcher.quoteReplacement("$" + "{" + key + "}"))));
                continue;
            }

            // 2) "标签 | 值格"：标签短且不含数字，右侧格子为空或只有下划线
            String rawLabel = cell.getText().trim();
            String label = cleanDetectedLabel(rawLabel);
            if (label.isEmpty() || rawLabel.length() > LABEL_MAX_LEN || label.matches(".*\\d.*")) {
                continue;
            }
            GridCell valueCell = nextCellInRow(table, cell);
            if (valueCell == null || !isBlankCell(valueCell.getText())) {
                continue;
            }
            String key = keyOf(labelToKey, label);
            // 字典查不到也保留：位置上确实要填东西，让用户在设置页指定字段，
            // 比"整张表只识别出两三个"好（现在主流程是坐标框，字段名可以后补）
            DocLayoutField field = build(table.getIndex(), valueCell, key, label,
                    key == null ? null : "${" + key + "}");
            applyStyleFrom(cells, valueCell, field, cell);
            result.add(field);
        }
    }

    private DocLayoutField build(int tableIndex, GridCell cell, String key, String label, String template) {
        DocLayoutField field = new DocLayoutField();
        field.setFieldKey(key);
        field.setLabel(label);
        field.setBindType(DocLayoutField.BIND_CELL);
        field.setT(tableIndex);
        field.setR(cell.getRow());
        field.setC(cell.getCol());
        field.setContentTemplate(template);
        field.setFontSize(BigDecimal.valueOf(12));
        field.setBold(0);
        field.setAlign("LEFT");
        field.setColor("#000000");
        field.setPage(1);
        return field;
    }

    private GridCell nextCellInRow(GridTable table, GridCell label) {
        for (GridCell candidate : table.cellsInRow(label.getRow())) {
            if (candidate.getCol() >= label.endCol()) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isBlankCell(String text) {
        if (text == null || text.isBlank()) {
            return true;
        }
        // 只有下划线/空格/冒号的也算空白位
        return text.replaceAll("[_\\s:：]", "").isEmpty();
    }

    /** 逻辑坐标 → 单元格，用与写入相同的一套归一化规则 */
    private Map<String, XWPFTableCell> mapCells(XWPFDocument doc, int tableIndex) {
        Map<String, XWPFTableCell> map = new LinkedHashMap<>();
        List<XWPFTable> tables = doc.getTables();
        if (tableIndex < 0 || tableIndex >= tables.size()) {
            return map;
        }
        List<XWPFTableRow> rows = tables.get(tableIndex).getRows();
        WordCellOwner owner = new WordCellOwner(rows.size());
        for (int r = 0; r < rows.size(); r++) {
            int cursor = 0;
            for (XWPFTableCell cell : rows.get(r).getTableCells()) {
                CTTcPr pr = cell.getCTTc().getTcPr();
                int span = gridSpan(pr);
                XWPFTableCell target = cell;
                if (isVerticalContinue(pr) && r > 0) {
                    XWPFTableCell above = owner.find(r - 1, cursor);
                    if (above != null) {
                        target = above;
                    }
                }
                for (int i = 0; i < span; i++) {
                    owner.set(r, cursor + i, target);
                    map.put(r + ":" + (cursor + i), target);
                }
                cursor += span;
            }
        }
        return map;
    }

    /** 用小表格记录每个逻辑位置归属哪个单元格（表可能很宽，按需扩容） */
    private static final class WordCellOwner {
        private final XWPFTableCell[][] grid;
        private final int width = 64;

        WordCellOwner(int rows) {
            this.grid = new XWPFTableCell[rows][width];
        }

        void set(int row, int col, XWPFTableCell cell) {
            if (col >= 0 && col < width) {
                grid[row][col] = cell;
            }
        }

        XWPFTableCell find(int row, int col) {
            if (row < 0 || row >= grid.length) {
                return null;
            }
            if (col >= 0 && col < width && grid[row][col] != null) {
                return grid[row][col];
            }
            for (int i = Math.min(col, width - 1); i >= 0; i--) {
                if (grid[row][i] != null) {
                    return grid[row][i];
                }
            }
            return null;
        }
    }

    /** 优先取值格样式；值格是空的（只有下划线）就用标签格样式，避免一律退回默认 12 号字 */
    private void applyStyleFrom(Map<String, XWPFTableCell> cells, GridCell valueCell,
                                DocLayoutField field, GridCell labelCell) {
        XWPFTableCell cell = cells.get(valueCell.getRow() + ":" + valueCell.getCol());
        if (cell == null || cell.getParagraphs().isEmpty() || cell.getParagraphs().get(0).getRuns().isEmpty()) {
            cell = cells.get(labelCell.getRow() + ":" + labelCell.getCol());
        }
        if (cell == null || cell.getParagraphs().isEmpty()) {
            return;
        }
        XWPFParagraph paragraph = cell.getParagraphs().get(0);
        if (paragraph.getAlignment() != null) {
            field.setAlign(mapAlign(paragraph.getAlignment()));
        }
        for (XWPFRun run : paragraph.getRuns()) {
            if (run.getFontSizeAsDouble() != null) {
                field.setFontSize(BigDecimal.valueOf(run.getFontSizeAsDouble()));
            }
            if (run.isBold()) {
                field.setBold(1);
            }
            if (run.getColor() != null && !run.getColor().isBlank()) {
                field.setColor("#" + run.getColor().replace("#", ""));
            }
            if (run.getFontFamily() != null && !run.getFontFamily().isBlank()) {
                field.setFontFamily(run.getFontFamily());
            }
            break;
        }
    }

    private String mapAlign(ParagraphAlignment alignment) {
        return switch (alignment.name()) {
            case "CENTER" -> "CENTER";
            case "RIGHT" -> "RIGHT";
            default -> "LEFT";
        };
    }

    /** 字段字典：标签/同义词 → 字段键 */
    /**
     * 标签 → 字段键。先精确匹配；不中再去掉空格/标点做包含匹配。
     * <p>
     * 几何识别会把多行表头拼在一起（"GrossWeight 毛重（公斤）"），
     * 或者把空格吃掉（"NotifyParty"），精确匹配会漏掉一大半。
     */
    private String keyOf(Map<String, String> index, String label) {
        if (label == null || label.isBlank()) {
            return null;
        }
        String normalized = DirectionResolver.normalizeLabel(label);
        String exact = index.get(normalized);
        if (exact != null) {
            return exact;
        }
        // 括号里的内容多半是中文注解（"GrossWeight 毛重（公斤）"），去掉再比
        String compact = compact(stripBrackets(normalized));
        if (compact.isEmpty()) {
            return null;
        }
        String bestKey = null;
        int bestLen = 0;
        for (Map.Entry<String, String> entry : index.entrySet()) {
            String key = compact(stripBrackets(entry.getKey()));
            if (key.length() >= 2 && compact.contains(key) && key.length() > bestLen) {
                bestLen = key.length();
                bestKey = entry.getValue();
            }
        }
        if (bestKey != null) {
            return bestKey;
        }
        // 标签被截断的情况（"TotalNumberofContainersor"）：字典键以它开头也算
        if (compact.length() >= 12) {
            for (Map.Entry<String, String> entry : index.entrySet()) {
                String key = compact(stripBrackets(entry.getKey()));
                if (key.startsWith(compact) || compact.startsWith(key)) {
                    return entry.getValue();
                }
            }
        }
        // 模板里常有拼写错误（Freigent / Freight），允许 1~2 个字符的差异
        int bestDistance = Integer.MAX_VALUE;
        for (Map.Entry<String, String> entry : index.entrySet()) {
            String key = compact(stripBrackets(entry.getKey()));
            if (key.length() < 6) {
                continue;
            }
            for (String piece : compact.split("(?=[A-Z])|(?<=[A-Z])")) {
                if (piece.length() < 6) {
                    continue;
                }
                int distance = editDistance(piece, key);
                if (distance <= 2 && distance < bestDistance) {
                    bestDistance = distance;
                    bestKey = entry.getValue();
                }
            }
        }
        return bestKey;
    }

    /** 去掉括号及其内容 */
    private String stripBrackets(String text) {
        return text.replaceAll("[(（\\[【][^)）\\]】]*[)）\\]】]", " ");
    }

    private int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length()];
    }

    private String compact(String text) {
        return text.replaceAll("[\\s\\-_.·:：/()（）\\[\\]【】]+", "");
    }

    /**
     * 识别出的标签清洗：先压掉连续重复片段，再按最长有效前缀截断到 {@link #LABEL_MAX_LEN}。
     * <p>
     * 真实模板里同一单元格的文字会被多段合并，标签会变成
     * {@code 开题综述开题综述开题综述}；这种标签既不能入库也没法给人看。
     * 判据：整条标签若正好是某个片段的 N 次重复（N≥2、片段≥2 字），只留一份。
     */
    static String cleanDetectedLabel(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) {
            return text;
        }
        String collapsed = collapseRepeats(text);
        if (collapsed.length() > LABEL_MAX_LEN) {
            return collapsed.substring(0, LABEL_MAX_LEN).trim();
        }
        return collapsed;
    }

    /** 整串 = 同一片段重复 N 次时压成一份；否则原样返回 */
    private static String collapseRepeats(String text) {
        int n = text.length();
        for (int unitLen = 2; unitLen <= n / 2; unitLen++) {
            if (n % unitLen != 0) {
                continue;
            }
            String unit = text.substring(0, unitLen);
            boolean repeated = true;
            for (int at = unitLen; at < n; at += unitLen) {
                if (!text.regionMatches(at, unit, 0, unitLen)) {
                    repeated = false;
                    break;
                }
            }
            if (repeated) {
                return unit;
            }
        }
        return text;
    }
    /**
     * 字段字典（B25：按模板取，一个模板一个字典）。
     * <p>
     * 别名有语境：同一个词在不同文件里近义词不同，所以只认本模板的字典行
     * （{@code template_id = templateId}）；{@code template_id IS NULL} 的种子行不参与匹配。
     * 索引同时收中文标签与别名（synonyms）。
     */
    private Map<String, String> loadLabelIndex(Long templateId) {
        Map<String, String> index = new LinkedHashMap<>();
        List<DocFieldDict> list = fieldDictMapper.selectByTemplateId(templateId);
        for (DocFieldDict dict : list) {
            put(index, dict.getLabel(), dict.getFieldKey());
            for (String synonym : parseSynonyms(dict.getSynonyms())) {
                put(index, synonym, dict.getFieldKey());
            }
        }
        return index;
    }

    private void put(Map<String, String> index, String label, String key) {
        String normalized = DirectionResolver.normalizeLabel(label);
        if (!normalized.isEmpty()) {
            index.putIfAbsent(normalized, key);
        }
    }

    private List<String> parseSynonyms(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private int gridSpan(CTTcPr pr) {
        if (pr == null || !pr.isSetGridSpan()) {
            return 1;
        }
        CTDecimalNumber span = pr.getGridSpan();
        return span.getVal() == null ? 1 : Math.max(1, span.getVal().intValue());
    }

    private boolean isVerticalContinue(CTTcPr pr) {
        if (pr == null || !pr.isSetVMerge()) {
            return false;
        }
        Object val = pr.getVMerge().getVal();
        return val == null || String.valueOf(val).toLowerCase().contains("continue");
    }
}


