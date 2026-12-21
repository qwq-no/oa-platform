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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        // B27：标签索引不再只含本模板，缺的标签会去全库找（多数优先，平手取 id 最小）
        LabelIndex labelToKey = loadLabelIndex(templateId);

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
            int added = 0;
            for (DocLayoutField f : fromCells) {
                if (f.getLabel() == null) {
                    continue;
                }
                // 用字典给字段键兜底；标签重复也先加入，交给后面的预印文字守卫和
                // 坐标去重：表内标签定位可能落在正文标题上，而几何反推的空白格才是对的
                f.setLabel(cleanDetectedLabel(f.getLabel()));
                String key = keyOf(labelToKey, f.getLabel());
                f.setFieldKey(key);
                f.setContentTemplate(key == null ? null : "${" + key + "}");
                result.add(f);
                added++;
            }
            log.info("模板 {} 从空白格子反推出 {} 个锚点", templateId, added);
        } catch (Exception e) {
            log.warn("格子反推锚点失败: {}", e.getMessage());
        }

        // 统一成坐标锚点（红线）：位置由预览里的百分比决定，生成时按坐标绘制。
        // B108：识别结果只保留有纸面坐标的字段。拿不到四坐标的锚点不是"定位框"，
        // 不再降级成 CELL/TEXT 混在结果里（那只会让界面出现「未定位」），直接丢弃；
        // 过滤必须在 applyAiSuggestions 之前，免得无坐标标签也去调模型起键。
        List<DocLayoutField> boxed = new ArrayList<>();
        for (DocLayoutField f : result) {
            if (!hasBox(f)) {
                continue;
            }
            f.setLabel(cleanDetectedLabel(f.getLabel()));
            f.setBindType(DocLayoutField.BIND_BOX);
            if (f.getLineRows() == null || f.getLineRows() < 1) {
                f.setLineRows(1);
            }
            if (f.getPage() == null) {
                f.setPage(1);
            }
            // 命中字典才有键；未命中时键为空、标签原样带出（英文键由后续模型生成）
            f.setDictMatched(f.getFieldKey() != null && !f.getFieldKey().isBlank());
            f.setAiSuggested(Boolean.FALSE);
            boxed.add(f);
        }
        if (boxed.size() < result.size()) {
            log.info("模板 {} 丢弃 {} 个无纸面坐标的锚点", templateId, result.size() - boxed.size());
        }
        result = boxed;

        // B116：最终守卫——框里不能压着模板预印文字（占位符 token 除外）。
        // 必须在 AI 起键之前，避免给注定要丢弃的框浪费一次模型调用。
        if (!result.isEmpty()) {
            List<DocLayoutField> guarded = geoLocator.dropFieldsCoveringText(
                    bytes, result, template.getName());
            if (guarded != null) {
                if (guarded.size() < result.size()) {
                    log.info("模板 {} 预印文字守卫丢弃 {} 个字段",
                            templateId, result.size() - guarded.size());
                }
                result = guarded;
            }
        }
        // 同一个空白格可能被"表内标签定位"和"几何反推"各产出一条（PDF 抽字丢空格后
        // 标签文本还不完全一样，如 "B/L No." 与 "B/LNo."），按页面 + 坐标去重。
        result = dedupeByBox(result);

        // 字典没命中的标签批量问一次模型拿英文键；模型不可用时静默跳过（B23）
        applyAiSuggestions(templateId, result);

        // 按"页面 → 从上到下 → 从左到右"排序：编号要和人在纸上读的顺序一致，
        // 否则会出现 8 在左上、9 在右下这种乱序
        result.sort(java.util.Comparator
                .comparingInt((DocLayoutField f) -> f.getPage() == null ? 1 : f.getPage())
                .thenComparingDouble(f -> f.getPosY() == null ? 0d : f.getPosY().doubleValue())
                .thenComparingDouble(f -> f.getPosX() == null ? 0d : f.getPosX().doubleValue()));
        log.info("模板 {} 自动识别出 {} 个锚点", templateId, result.size());
        return result;
    }

    /** 四个纸面坐标都齐全且为正数，才有资格作为一个可画的定位框（B108）。 */
    private static boolean hasBox(DocLayoutField f) {
        return positive(f.getPosX()) && positive(f.getPosY())
                && positive(f.getPosW()) && positive(f.getPosH());
    }

    private static boolean positive(BigDecimal v) {
        return v != null && v.signum() > 0;
    }

    /** 页面 + 百分比矩形去重；同一空白格只保留先出现的一条 */
    private List<DocLayoutField> dedupeByBox(List<DocLayoutField> fields) {
        Set<String> seen = new HashSet<>();
        List<DocLayoutField> out = new ArrayList<>();
        for (DocLayoutField f : fields) {
            if (f.getPosX() == null || f.getPosY() == null
                    || f.getPosW() == null || f.getPosH() == null) {
                continue;
            }
            String key = (f.getPage() == null ? 1 : f.getPage()) + "|"
                    + Math.round(f.getPosX().doubleValue() * 100)
                    + "|" + Math.round(f.getPosY().doubleValue() * 100)
                    + "|" + Math.round(f.getPosW().doubleValue() * 100)
                    + "|" + Math.round(f.getPosH().doubleValue() * 100);
            if (seen.add(key)) {
                out.add(f);
            }
        }
        return out;
    }

    /**
     * 给字典没命中的标签补英文键（B23）。
     * <p>
     * 只送 {@code fieldKey} 为空的标签、按标签去重后**一次批量**送出；命中字典的条目不送，
     * 省一次模型调用。任何异常都只记 warn：识别结果照常返回，只是没有键。
     * 建议的键是本批的瞬时结果（{@code aiSuggested=true}），不写字典。
     */
    private void applyAiSuggestions(Long templateId, List<DocLayoutField> result) {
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
            suggestions = aiKeySuggester.suggest(templateId, labels);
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
    private void detectInParagraphs(XWPFDocument doc, LabelIndex labelToKey,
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
                               LabelIndex labelToKey, List<DocLayoutField> result) {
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

    /**
     * 标签 → 字段键。先精确匹配；不中再去掉空格/标点做包含匹配。
     * <p>
     * 几何识别会把多行表头拼在一起（"GrossWeight 毛重（公斤）"），
     * 或者把空格吃掉（"NotifyParty"），精确匹配会漏掉一大半。
     * <p>
     * B27：匹配统一走 {@link LabelIndex}，键可能来自本模板，也可能来自全库复用。
     * 模糊匹配里长度相同的候选按标签字符串字典序定序（以前依赖 Map 遍历顺序，
     * 换个 JVM 就可能换一个键），保证同一份字典连跑两次结果一致。
     */
    private String keyOf(LabelIndex index, String label) {
        if (label == null || label.isBlank()) {
            return null;
        }
        String normalized = DirectionResolver.normalizeLabel(label);
        String exact = index.resolve(normalized);
        if (exact != null) {
            return exact;
        }
        // 括号里的内容多半是中文注解（"GrossWeight 毛重（公斤）"），去掉再比
        String compact = compact(stripBrackets(normalized));
        if (compact.isEmpty()) {
            return null;
        }
        String bestLabel = null;
        int bestLen = 0;
        for (String candidate : index.labels()) {
            String text = compact(stripBrackets(candidate));
            if (text.length() < 2 || !compact.contains(text)) {
                continue;
            }
            if (text.length() > bestLen
                    || (text.length() == bestLen && bestLabel != null && candidate.compareTo(bestLabel) < 0)) {
                bestLen = text.length();
                bestLabel = candidate;
            }
        }
        if (bestLabel != null) {
            return index.resolve(bestLabel);
        }
        // 截断与拼写错误：候选先按字典序排好，同条件下结果确定
        List<String> sorted = index.sortedLabels();
        // 标签被截断的情况（"TotalNumberofContainersor"）：字典键以它开头也算
        if (compact.length() >= 12) {
            for (String candidate : sorted) {
                String text = compact(stripBrackets(candidate));
                if (text.startsWith(compact) || compact.startsWith(text)) {
                    return index.resolve(candidate);
                }
            }
        }
        // 模板里常有拼写错误（Freigent / Freight），允许 1~2 个字符的差异
        int bestDistance = Integer.MAX_VALUE;
        String bestCandidate = null;
        for (String candidate : sorted) {
            String text = compact(stripBrackets(candidate));
            if (text.length() < 6) {
                continue;
            }
            for (String piece : compact.split("(?=[A-Z])|(?<=[A-Z])")) {
                if (piece.length() < 6) {
                    continue;
                }
                int distance = editDistance(piece, text);
                if (distance <= 2 && distance < bestDistance) {
                    bestDistance = distance;
                    bestCandidate = candidate;
                }
            }
        }
        return bestCandidate == null ? null : index.resolve(bestCandidate);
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
     * 字段字典索引（B27：跨字典复用，口径 D-16）。
     * <p>
     * 建立索引读两批行：本模板的字典行 + 本模板以外的全部字典行（含 {@code template_id IS NULL}
     * 的种子行）。匹配顺序写死在 {@link LabelIndex#seal()} 里：本模板永远最高优先，
     * 本模板没有这个标签才去全库取出现次数最多的键，次数相同取最早出现那一行（id 最小）的键。
     * 只读：不写字典、不加缓存（写仍按模板隔离，D-14）。
     */
    private LabelIndex loadLabelIndex(Long templateId) {
        LabelIndex index = new LabelIndex();
        int ownRows = addRows(index, fieldDictMapper.selectByTemplateId(templateId), true);
        int outsideRows = addRows(index, fieldDictMapper.selectOutsideTemplate(templateId), false);
        index.seal();
        log.info("字典索引：模板 {} 本模板 {} 行 + 全库可复用 {} 行，解析出 {} 个标签",
                templateId, ownRows, outsideRows, index.size());
        return index;
    }

    private int addRows(LabelIndex index, List<DocFieldDict> rows, boolean ownTemplate) {
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        for (DocFieldDict row : rows) {
            index.add(row, ownTemplate, parseSynonyms(row.getSynonyms()));
        }
        return rows.size();
    }

    /**
     * 标签 → 键的索引，带出现次数与"最早一行"。
     * <p>
     * 同一行里 {@code label} 与它的某个 {@code synonym} 相同时只计 1 次；
     * 同一标签下多个键时按"次数最多 → 该键最早出现的行 id 最小"定序，
     * 比较的是行 id，不是查询返回顺序，所以同一份字典连跑两次结果相同。
     */
    private static final class LabelIndex {

        /** 某个键的命中统计 */
        private static final class Hit {
            private int count;
            private long firstId = Long.MAX_VALUE;
            private Long firstTemplateId;
        }

        /** 一个标签最终选中的键 */
        private record Match(String key, int count, int total, long rowId, Long templateId,
                             boolean fromOther, boolean tie) {
        }

        private final Map<String, Map<String, Hit>> ownByLabel = new HashMap<>();
        private final Map<String, Map<String, Hit>> allByLabel = new HashMap<>();
        private final Map<String, Match> resolved = new LinkedHashMap<>();
        private final Set<String> reuseLogged = new HashSet<>();

        void add(DocFieldDict row, boolean ownRow, List<String> synonyms) {
            if (row == null || row.getFieldKey() == null || row.getFieldKey().isBlank()) {
                return;
            }
            // 一行只计一次：label 与 synonym 撞车时先去重
            Set<String> labels = new LinkedHashSet<>();
            addNormalized(labels, row.getLabel());
            for (String synonym : synonyms) {
                addNormalized(labels, synonym);
            }
            if (ownRow) {
                for (String label : labels) {
                    merge(ownByLabel, label, row);
                }
            }
            for (String label : labels) {
                merge(allByLabel, label, row);
            }
        }

        private static void addNormalized(Set<String> target, String raw) {
            if (raw == null) {
                return;
            }
            String normalized = DirectionResolver.normalizeLabel(raw);
            if (!normalized.isEmpty()) {
                target.add(normalized);
            }
        }

        private static void merge(Map<String, Map<String, Hit>> target, String label, DocFieldDict row) {
            Hit hit = target.computeIfAbsent(label, k -> new HashMap<>())
                    .computeIfAbsent(row.getFieldKey(), k -> new Hit());
            hit.count++;
            long id = row.getId() == null ? Long.MAX_VALUE : row.getId();
            if (id < hit.firstId) {
                hit.firstId = id;
                hit.firstTemplateId = row.getTemplateId();
            }
        }

        /** 定稿：每个标签算出唯一答案（本模板优先 → 全库多数 → 平手取 id 最小） */
        void seal() {
            resolved.clear();
            for (Map.Entry<String, Map<String, Hit>> entry : allByLabel.entrySet()) {
                Map<String, Hit> own = ownByLabel.get(entry.getKey());
                boolean fromOther = own == null || own.isEmpty();
                Match match = pick(fromOther ? entry.getValue() : own, fromOther);
                if (match != null) {
                    resolved.put(entry.getKey(), match);
                }
            }
        }

        private static Match pick(Map<String, Hit> hits, boolean fromOther) {
            String bestKey = null;
            Hit best = null;
            int total = 0;
            for (Map.Entry<String, Hit> entry : hits.entrySet()) {
                Hit hit = entry.getValue();
                total += hit.count;
                if (best == null || hit.count > best.count
                        || (hit.count == best.count && hit.firstId < best.firstId)) {
                    best = hit;
                    bestKey = entry.getKey();
                }
            }
            if (best == null) {
                return null;
            }
            boolean tie = false;
            for (Hit hit : hits.values()) {
                if (hit != best && hit.count == best.count) {
                    tie = true;
                    break;
                }
            }
            return new Match(bestKey, best.count, total, best.firstId, best.firstTemplateId, fromOther, tie);
        }

        /** 查键；跨字典复用时按标签记一行日志（同一标签只记一次） */
        String resolve(String label) {
            if (label == null) {
                return null;
            }
            String normalized = DirectionResolver.normalizeLabel(label);
            Match match = resolved.get(normalized);
            if (match == null) {
                return null;
            }
            if (match.fromOther() && reuseLogged.add(normalized)) {
                log.info("跨字典复用：标签「{}」→ {}（次数 {}/{}，来源{}）{}",
                        normalized, match.key(), match.count(), match.total(), sourceOf(match),
                        match.tie() ? "，平手，取 id 最小" : "");
            }
            return match.key();
        }

        private static String sourceOf(Match match) {
            return match.templateId() == null
                    ? "种子行 " + match.rowId()
                    : "模板 " + match.templateId() + " 行 " + match.rowId();
        }

        Set<String> labels() {
            return resolved.keySet();
        }

        /** 字典序遍历用：截断/拼写匹配时同条件下结果确定 */
        List<String> sortedLabels() {
            List<String> labels = new ArrayList<>(resolved.keySet());
            Collections.sort(labels);
            return labels;
        }

        int size() {
            return resolved.size();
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


