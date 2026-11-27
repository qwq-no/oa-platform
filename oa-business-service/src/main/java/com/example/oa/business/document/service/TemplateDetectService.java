package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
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
    private final FileStorageService fileStorageService;
    private final TemplateService templateService;
    private final DocFieldDictMapper fieldDictMapper;
    private final ObjectMapper objectMapper;

    public List<DocLayoutField> detect(Long templateId) throws Exception {
        DocTemplate template = templateService.require(templateId);
        DocFile file = fileStorageService.require(template.getDocxFileId());
        Map<String, String> labelToKey = loadLabelIndex(template.getDocType());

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
        }
        log.info("模板 {} 自动识别出 {} 个字段", templateId, result.size());
        return result;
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
            String label = DirectionResolver.normalizeLabel(cell.getText());
            if (label.isEmpty() || label.length() > LABEL_MAX_LEN || label.matches(".*\\d.*")) {
                continue;
            }
            GridCell valueCell = nextCellInRow(table, cell);
            if (valueCell == null || !isBlankCell(valueCell.getText())) {
                continue;
            }
            String key = labelToKey.get(label);
            if (key == null) {
                continue; // 字典里没有的标签先不猜，避免造出一堆空字段
            }
            DocLayoutField field = build(table.getIndex(), valueCell, key, cell.getText(), "${" + key + "}");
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
    private Map<String, String> loadLabelIndex(String docType) {
        Map<String, String> index = new LinkedHashMap<>();
        if (docType == null) {
            return index;
        }
        List<DocFieldDict> list = fieldDictMapper.selectList(new LambdaQueryWrapper<DocFieldDict>()
                .eq(DocFieldDict::getDocType, docType));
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


