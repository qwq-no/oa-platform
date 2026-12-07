package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.DirectionResolver;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.render.DocxCellWriter;
import com.example.oa.business.document.render.DocxBoxWriter;
import com.example.oa.business.document.render.DocxTextWriter;
import com.example.oa.business.document.render.PdfLayoutRenderer;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模板字段绑定与按绑定生成。
 * <p>
 * CELL 绑定写回 docx 单元格（版式由 Word 保证）；BOX 绑定在转 PDF 后按坐标绘制。
 * 两者可以混用：表格部分用单元格，表外空白用坐标框。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LayoutService {

    private final DocLayoutFieldMapper layoutFieldMapper;
    private final DocExtractTaskMapper extractTaskMapper;
    private final TemplateService templateService;
    private final ExtractService extractService;
    private final FileStorageService fileStorageService;
    private final DocxCellWriter cellWriter;
    private final DocxTextWriter textWriter;
    private final DocGridParser gridParser;
    private final DocxBoxWriter boxWriter;
    private final PdfLayoutRenderer pdfLayoutRenderer;
    private final PdfConvertService pdfConvertService;
    private final RenderService renderService;

    public List<DocLayoutField> list(Long templateId) {
        return layoutFieldMapper.selectList(new LambdaQueryWrapper<DocLayoutField>()
                .eq(DocLayoutField::getTemplateId, templateId)
                .orderByAsc(DocLayoutField::getSortNo)
                .orderByAsc(DocLayoutField::getId));
    }

    /** 整表保存绑定：按 field_key 去重，先删后插（前端一次提交全部框） */
    @Transactional
    public List<DocLayoutField> saveAll(Long templateId, List<DocLayoutField> fields) {
        templateService.require(templateId);
        layoutFieldMapper.delete(new LambdaQueryWrapper<DocLayoutField>()
                .eq(DocLayoutField::getTemplateId, templateId));
        List<DocLayoutField> saved = new ArrayList<>();
        int index = 0;
        for (DocLayoutField field : fields) {
            field.setId(null);
            field.setTemplateId(templateId);
            if (field.getFieldKey() != null && !field.getFieldKey().isBlank()) {
                field.setFieldKey(DirectionResolver.normalizeKey(field.getFieldKey()));
            }
            field.setBindType(normalizeBindType(field.getBindType()));
            field.setSortNo(index++);
            // 位置才是真正的唯一键：同一位置只保留一条绑定，后写的覆盖先写的
            if (field.getBindType() != null && DocLayoutField.BIND_CELL.equals(field.getBindType())
                    && field.getT() != null && field.getR() != null && field.getC() != null) {
                layoutFieldMapper.delete(new LambdaQueryWrapper<DocLayoutField>()
                        .eq(DocLayoutField::getTemplateId, templateId)
                        .eq(DocLayoutField::getBindType, DocLayoutField.BIND_CELL)
                        .eq(DocLayoutField::getT, field.getT())
                        .eq(DocLayoutField::getR, field.getR())
                        .eq(DocLayoutField::getC, field.getC()));
            }
            // TEXT：同一段落同一位置只保留一条
            if (DocLayoutField.BIND_TEXT.equals(field.getBindType())
                    && field.getR() != null && field.getCharStart() != null) {
                layoutFieldMapper.delete(new LambdaQueryWrapper<DocLayoutField>()
                        .eq(DocLayoutField::getTemplateId, templateId)
                        .eq(DocLayoutField::getBindType, DocLayoutField.BIND_TEXT)
                        .eq(DocLayoutField::getR, field.getR())
                        .eq(DocLayoutField::getCharStart, field.getCharStart()));
            }
            // 字段键为空 ⇒ 常量绑定：内容模板整段原样输出
            if ((field.getContentTemplate() == null || field.getContentTemplate().isBlank())
                    && field.getFieldKey() != null && !field.getFieldKey().isBlank()) {
                field.setContentTemplate("${" + field.getFieldKey() + "}");
            }
            if (field.getAlign() == null) {
                field.setAlign("LEFT");
            }
            if (field.getColor() == null) {
                field.setColor("#000000");
            }
            if (field.getPage() == null) {
                field.setPage(1);
            }
            if (field.getBold() == null) {
                field.setBold(0);
            }
            layoutFieldMapper.insert(field);
            saved.add(field);
        }
        return saved;
    }

    private String normalizeBindType(String bindType) {        if (DocLayoutField.BIND_TEXT.equals(bindType)) {
            return DocLayoutField.BIND_TEXT;
        }
        return DocLayoutField.BIND_CELL.equals(bindType) ? DocLayoutField.BIND_CELL : DocLayoutField.BIND_BOX;
    }

    @Transactional
    public void delete(Long id) {
        layoutFieldMapper.deleteById(id);
    }

    /**
     * 按绑定生成文件。
     *
     * @param format docx 只应用 CELL 绑定；pdf 会额外应用 BOX 绑定
     */
    public DocFile render(Long taskId, String format) throws Exception {
        DocExtractTask task = extractTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在: " + taskId);
        }
        return renderWithValues(task.getTemplateId(), extractService.valuesOf(taskId), format, taskId);
    }

    /**
     * 无源渲染（B34）：不建任务、不读 {@code doc_extract_*}，直接把给定值写进模板。
     * <p>
     * 渲染主体与 {@link #render(Long, String)} 完全同一段代码——同一个模板、同一批绑定、
     * 同一套写值优先级，所以"有源/无源"产出的文件结构一致，只是值从参数来。
     */
    public DocFile renderWithValues(Long templateId, Map<String, String> values, String format)
            throws Exception {
        return renderWithValues(templateId, values, format, null);
    }

    private DocFile renderWithValues(Long templateId, Map<String, String> values, String format,
                                     Long taskId) throws Exception {
        String fmt = format == null || format.isBlank() ? "pdf" : format.toLowerCase();
        Draft draft = draft(templateId, values, taskId);
        if ("docx".equals(fmt)) {
            return fileStorageService.store(docxOf(draft), draft.baseName() + ".docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "generated");
        }
        return fileStorageService.store(pdfOf(draft), draft.baseName() + ".pdf", "application/pdf", "generated");
    }

    /**
     * 已写值的 docx 与续接上下文（B37）。
     * <p>
     * 一键生成要"先渲染、再转 PDF、再决定落哪几份"，且失败时一份都不留，
     * 所以渲染与落盘拆成两步：{@link #draft} 只产字节，{@link #pdfOf} / {@link #docxOf} 才定格式。
     */
    public record Draft(String baseName, byte[] docx, List<DocLayoutField> fields,
                        Map<String, String> values) {
    }

    public Draft draft(Long templateId, Map<String, String> values) throws Exception {
        return draft(templateId, values, null);
    }

    public byte[] renderPdfBytes(Long templateId, Map<String, String> values) throws Exception {
        return pdfOf(draft(templateId, values));
    }

    public byte[] renderDocxBytes(Long templateId, Map<String, String> values) throws Exception {
        return docxOf(draft(templateId, values));
    }

    /** 渲染前半段：占位符、单元格、文本锚点写进 docx，但不转 PDF、不落盘 */
    public Draft draft(Long templateId, Map<String, String> values, Long taskId) throws Exception {
        DocTemplate template = templateService.require(templateId);
        List<DocLayoutField> fields = list(template.getId());
        if (fields.isEmpty()) {
            throw new BusinessException("模板还没有字段绑定，请先在设置里标注");
        }

        if (values == null) {
            values = Map.of();
        }
        DocFile templateFile = fileStorageService.require(template.getDocxFileId());

        byte[] docx;
        try (InputStream in = Files.newInputStream(fileStorageService.pathOf(templateFile))) {
            docx = in.readAllBytes();
        }

        // 1) 单元格绑定
        List<DocxCellWriter.CellText> cells = new ArrayList<>();
        for (DocLayoutField f : fields) {
            if (!DocLayoutField.BIND_CELL.equals(f.getBindType()) || f.getT() == null
                    || f.getR() == null || f.getC() == null) {
                continue;
            }
            // 带字符区间的 CELL 是识别层"没有纸面坐标"时降级出来的锚点（原 TEXT），
            // 它描述的是单元格里的某段文字，不是整格替换；写整格会把模板正文冲掉。
            if (f.getCharStart() != null) {
                continue;
            }
            String text = compose(f, values);
            if (text.isBlank()) {
                continue;
            }
            cells.add(DocxCellWriter.CellText.builder()
                    .t(f.getT()).r(f.getR()).c(f.getC())
                    .text(text)
                    .fontFamily(f.getFontFamily())
                    .fontSize(f.getFontSize() == null ? null : f.getFontSize().floatValue())
                    .bold(Integer.valueOf(1).equals(f.getBold()))
                    .align(f.getAlign())
                    .color(f.getColor())
                    .build());
        }
        if (!cells.isEmpty()) {
            docx = cellWriter.write(docx, cells);
        }

        // 1.2) 文本锚点：正文段落用字符区间替换；单元格内的锚点改写整格文本。
        //      两种都交给 Word 排版，不需要坐标。
        List<DocxTextWriter.TextEdit> bodyEdits = new ArrayList<>();
        Map<String, List<DocxTextWriter.TextEdit>> cellEdits = new LinkedHashMap<>();
        Map<String, DocLayoutField> cellFieldByKey = new LinkedHashMap<>();
        for (DocLayoutField f : fields) {
            if (!DocLayoutField.BIND_TEXT.equals(f.getBindType()) || f.getR() == null
                    || f.getCharStart() == null) {
                continue;
            }
            String text = compose(f, values);
            if (text.isBlank()) {
                continue;
            }
            DocxTextWriter.TextEdit edit = new DocxTextWriter.TextEdit(f.getR(), f.getCharStart(),
                    f.getCharLen() == null ? 0 : f.getCharLen(), text,
                    f.getFontFamily(),
                    f.getFontSize() == null ? null : f.getFontSize().floatValue(),
                    f.getBold() == null ? null : Integer.valueOf(1).equals(f.getBold()),
                    f.getColor());
            if (f.getT() != null && f.getT() >= 0 && f.getC() != null) {
                String key = f.getT() + "-" + f.getR() + "-" + f.getC();
                cellEdits.computeIfAbsent(key, k -> new ArrayList<>()).add(edit);
                cellFieldByKey.putIfAbsent(key, f);
            } else {
                bodyEdits.add(edit);
            }
        }
        if (!bodyEdits.isEmpty()) {
            docx = textWriter.write(docx, bodyEdits);
        }
        if (!cellEdits.isEmpty()) {
            List<DocxTextWriter.CellEdit> cellEditsList = new ArrayList<>();
            for (Map.Entry<String, List<DocxTextWriter.TextEdit>> entry : cellEdits.entrySet()) {
                DocLayoutField f = cellFieldByKey.get(entry.getKey());
                for (DocxTextWriter.TextEdit e : entry.getValue()) {
                    cellEditsList.add(new DocxTextWriter.CellEdit(f.getT(), f.getR(), f.getC(),
                            e.charStart(), e.charLen(), e.text(),
                            f.getFontFamily(),
                            f.getFontSize() == null ? null : f.getFontSize().floatValue(),
                            Integer.valueOf(1).equals(f.getBold()), f.getColor()));
                }
            }
            docx = textWriter.writeCells(docx, cellEditsList);
        }

        // 1.5) 底稿里若还留着 ${占位符}，一并渲染：允许"标了的用框、没标的用占位符"混用。
        //      正式生成不保留占位符——未识别就是空白，成品里不能出现 ${xxx}。
        List<String> placeholderKeys = templateService.fieldKeysOf(template);
        if (!placeholderKeys.isEmpty()) {
            docx = RenderService.renderToBytes(new ByteArrayInputStream(docx), values);
        }

        // 同一个任务可以反复生成（改了值再生成），只带 taskId 会重名，
        // 下载时几份文件分不清，所以带上生成时间
        String stamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("MMdd-HHmmss"));
        String baseName = (template.getName() == null ? "layout" : template.getName())
                + (taskId == null ? "" : "-" + taskId) + "-" + stamp;
        return new Draft(baseName, docx, fields, values);
    }

    /** docx 输出：浮框字段退成"标签后追加文字 / 文本框"，得 docx 字节（不落盘） */
    public byte[] docxOf(Draft draft) throws Exception {
        byte[] docx = draft.docx();
        List<DocLayoutField> fields = draft.fields();
        Map<String, String> values = draft.values();
        String baseName = draft.baseName();
        {
            // 写值优先级：① 标签段落末尾（"订舱操作：" 后面）② 标签下方/右侧的单元格 ③ 浮动文本框。
            // 前两种交给 Word 排版，WPS / Word / LibreOffice 打开都不会偏。
            List<DocLayoutField> pending = new ArrayList<>();
            List<DocxCellWriter.LabelText> labelItems = new ArrayList<>();
            for (DocLayoutField f : fields) {
                if (!DocLayoutField.BIND_BOX.equals(f.getBindType()) || f.getPosX() == null
                        || f.getPosY() == null || f.getPosW() == null || f.getPosH() == null) {
                    continue;
                }
                String text = compose(f, values);
                if (text.isBlank()) {
                    continue;
                }
                pending.add(f);
                labelItems.add(new DocxCellWriter.LabelText(f.getLabel(), text,
                        f.getFontFamily(),
                        f.getFontSize() == null ? null : f.getFontSize().floatValue(),
                        Integer.valueOf(1).equals(f.getBold()), f.getColor(), false));
            }

            if (!labelItems.isEmpty()) {
                DocxCellWriter.AppendResult appended = cellWriter.appendAfterLabel(docx, labelItems);
                docx = appended.docx();
                pending.removeIf(f -> appended.handled().contains(f.getLabel()));
            }

            List<DocxCellWriter.CellText> cellItems = new ArrayList<>();
            List<DocxCellWriter.LabelText> newLineItems = new ArrayList<>();
            List<DocLayoutField> newLineFields = new ArrayList<>();
            List<DocxBoxWriter.BoxText> leftovers = new ArrayList<>();
            if (!pending.isEmpty()) {
                List<GridTable> tables = gridParser.parse(new ByteArrayInputStream(docx));
                for (DocLayoutField f : pending) {
                    String text = compose(f, values);
                    CellTarget target = resolveTargetCell(tables, f.getLabel(), f.getPosX() == null ? null
                            : (f.getPosX().doubleValue() + (f.getPosW() == null ? 0 : f.getPosW().doubleValue()) / 2) / 100d,
                    docx);
                    if (target == null || target.sameCell()) {
                        // 没有独立的值格（或标签与值同格 / 正文段落式表单）：
                        // 统一交给"标签段落追加"，标签后面换行写值
                        newLineItems.add(new DocxCellWriter.LabelText(f.getLabel(), text,
                                f.getFontFamily(),
                                f.getFontSize() == null ? null : f.getFontSize().floatValue(),
                                Integer.valueOf(1).equals(f.getBold()), f.getColor(), true));
                        newLineFields.add(f);
                        continue;
                    }
                    cellItems.add(DocxCellWriter.CellText.builder()
                            .t(target.t()).r(target.r()).c(target.c())
                            .text(text)
                            .fontFamily(f.getFontFamily())
                            .fontSize(f.getFontSize() == null ? null : f.getFontSize().floatValue())
                            .bold(Integer.valueOf(1).equals(f.getBold()))
                            .align(f.getAlign())
                            .color(f.getColor())
                            .build());
                }
            }
            if (!newLineItems.isEmpty()) {
                DocxCellWriter.AppendResult appended = cellWriter.appendAfterLabel(docx, newLineItems);
                docx = appended.docx();
                // 连段落里都找不到这个标签，只能退回文本框
                for (DocLayoutField f : newLineFields) {
                    if (appended.handled().contains(f.getLabel())) {
                        continue;
                    }
                    leftovers.add(new DocxBoxWriter.BoxText(
                            f.getPage() == null ? 1 : f.getPage(),
                            f.getPosX().floatValue(), f.getPosY().floatValue(),
                            f.getPosW().floatValue(), f.getPosH().floatValue(),
                            compose(f, values),
                            f.getFontSize() == null ? 11f : f.getFontSize().floatValue(),
                            Integer.valueOf(1).equals(f.getBold()),
                            f.getAlign(), f.getColor(), f.getFontFamily()));
                }
            }
            if (!cellItems.isEmpty()) {
                docx = cellWriter.append(docx, cellItems);
            }
            if (!leftovers.isEmpty()) {
                docx = boxWriter.write(docx, leftovers);
            }
            return docx;
        }
    }

    /** PDF 输出：docx → LibreOffice，再把 BOX 绑定按坐标画上去（不落盘） */
    public byte[] pdfOf(Draft draft) throws Exception {
        byte[] docx = draft.docx();
        List<DocLayoutField> fields = draft.fields();
        Map<String, String> values = draft.values();
        String baseName = draft.baseName();

        // 2) 转 PDF
        byte[] pdf = pdfConvertService.docxToPdf(docx, baseName + ".docx");

        // 3) 坐标框绑定
        List<PdfLayoutRenderer.FieldBox> boxes = new ArrayList<>();
        for (DocLayoutField f : fields) {
            if (!DocLayoutField.BIND_BOX.equals(f.getBindType()) || f.getPosX() == null || f.getPosY() == null
                    || f.getPosW() == null || f.getPosH() == null) {
                continue;
            }
            String text = compose(f, values);
            if (text.isBlank()) {
                continue;
            }
            boxes.add(PdfLayoutRenderer.FieldBox.builder()
                    .page(f.getPage() == null ? 1 : f.getPage())
                    .xPct(f.getPosX().floatValue()).yPct(f.getPosY().floatValue())
                    .wPct(f.getPosW().floatValue()).hPct(f.getPosH().floatValue())
                    .text(text)
                    .fontSize(f.getFontSize() == null ? 10f : f.getFontSize().floatValue())
                    .align(f.getAlign())
                    .color(f.getColor())
                    .rows(f.getLineRows() == null ? 1 : f.getLineRows())
                    .build());
        }
        if (!boxes.isEmpty()) {
            pdf = pdfLayoutRenderer.render(pdf, boxes);
        }

        return pdf;
    }

    private boolean isBlankCell(GridCell cell) {
        return cell.getText() == null || cell.getText().isBlank();
    }

    /** 目标单元格：表序号 + 逻辑行列 */
    private record CellTarget(int t, int r, int c, boolean sameCell) {
    }

    /**
     * 给锚点找一个能直接写值的表格单元格。
     * <ul>
     *   <li>标签格本身以"："结尾（如 {@code 订舱操作：}）→ 值接在同一格后面；</li>
     *   <li>否则（表头式标签，如 {@code Carrier (船东)}）→ 写到同列下一行的空格。</li>
     * </ul>
     * 找不到就返回 null，由调用方退回浮动文本框。
     */
    private CellTarget resolveTargetCell(List<GridTable> tables, String label, Double xFrac, byte[] docx) {
        if (label == null || label.isBlank()) {
            return null;
        }
        String want = DirectionResolver.compactLabel(label);
        if (want.isEmpty()) {
            return null;
        }
        for (GridTable table : tables) {
            for (GridCell cell : table.getCells()) {
                String raw = cell.getText() == null ? "" : cell.getText();
                String normalized = DirectionResolver.compactLabel(raw);
                if (normalized.isEmpty() || !normalized.contains(want)) {
                    continue;
                }
                // 只认"这一格就是这个标签"的情况：右侧那块大单元格里挤着好几个标签，
                // 往里追加会把值拼成一串
                if (normalized.length() > want.length() + 4) {
                    continue;
                }
                String trimmed = raw.trim();
                if (trimmed.endsWith("：") || trimmed.endsWith(":")) {
                    return new CellTarget(table.getIndex(), cell.getRow(), cell.getCol(), false);
                }
                // 先看"同一行、框横向位置"落到的那个格：
                // PACKAGES 这类锚点是空白格反推出来的，标签取的是左边那格的文字，
                // 值应该写回它自己那一格，而不是标签格的下一行
                if (xFrac != null) {
                    for (DocxCellWriter.ColumnSpan cs
                            : cellWriter.columnSpans(docx, table.getIndex(), cell.getRow())) {
                        if (xFrac < cs.xStart() || xFrac >= cs.xEnd() || cs.colStart() == cell.getCol()) {
                            continue;
                        }
                        GridCell same = table.covering(cell.getRow(), cs.colStart());
                        if (same != null && same != cell && isBlankCell(same)) {
                            return new CellTarget(table.getIndex(), same.getRow(), same.getCol(), false);
                        }
                    }
                }

                // 表头式标签：值是"同列下一行"的那个空格。
                // 用 covering 而不是 at：下一行经常是合并单元格，起点不在这一列上。
                GridCell below = table.covering(cell.getRow() + 1, cell.getCol());
                if (below != null && below != cell && isBlankCell(below)) {
                    return new CellTarget(table.getIndex(), below.getRow(), below.getCol(), false);
                }
                // 表头横跨多列时（Kind of packages 那种），用框的横向位置判断落在哪一列
                int span = Math.max(1, cell.getSpan());
                if (span > 1 && xFrac != null) {
                    java.util.List<DocxCellWriter.ColumnSpan> list =
                            cellWriter.columnSpans(docx, table.getIndex(), cell.getRow());
                    for (DocxCellWriter.ColumnSpan cs : list) {
                        if (xFrac < cs.xStart() || xFrac >= cs.xEnd()) {
                            continue;
                        }
                        if (cs.colStart() < cell.getCol() || cs.colStart() >= cell.getCol() + span) {
                            continue;
                        }
                        GridCell hit = table.covering(cell.getRow() + 1, cs.colStart());
                        if (hit != null && hit != cell && isBlankCell(hit)) {
                            return new CellTarget(table.getIndex(), hit.getRow(), hit.getCol(), false);
                        }
                    }
                }
                for (int cc = cell.getCol(); cc < cell.getCol() + span; cc++) {
                    GridCell cand = table.covering(cell.getRow() + 1, cc);
                    if (cand != null && cand != cell && isBlankCell(cand)) {
                        return new CellTarget(table.getIndex(), cand.getRow(), cand.getCol(), false);
                    }
                }
                // 标签和值在同一个合并格里（Shipper 这种大块）：在标签后面换行写
                if (below == cell) {
                    return new CellTarget(table.getIndex(), cell.getRow(), cell.getCol(), true);
                }
                return null;
            }
        }
        return null;
    }

    /**
     * 内容模板渲染。
     * <ul>
     *   <li>模板含 ${字段}：值缺失时整段不输出（避免只出 "¥元"）；</li>
     *   <li>模板不含占位，或字段键为空：按常量原样输出；</li>
     *   <li>老数据没有 contentTemplate：退回 前缀+值+后缀。</li>
     * </ul>
     */
    private String compose(DocLayoutField field, Map<String, String> values) {
        String tpl = field.getContentTemplate();
        if (tpl == null || tpl.isBlank()) {
            String value = valueOf(values, field.getFieldKey());
            if (value == null || value.isBlank()) {
                return "";
            }
            String prefix = field.getPrefixText() == null ? "" : field.getPrefixText();
            String suffix = field.getSuffixText() == null ? "" : field.getSuffixText();
            return prefix + value + suffix;
        }
        if (field.getFieldKey() == null || field.getFieldKey().isBlank()) {
            return tpl;
        }
        String key = DirectionResolver.normalizeKey(field.getFieldKey());
        // 内容模板里用户可能写成 ${ContractNo}，按不区分大小写替换
        java.util.regex.Pattern token = java.util.regex.Pattern.compile(
                "\\$\\{" + java.util.regex.Pattern.quote(key) + "}",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher matcher = token.matcher(tpl);
        if (!matcher.find()) {
            return tpl;
        }
        String value = valueOf(values, field.getFieldKey());
        if (value == null || value.isBlank()) {
            return "";
        }
        return matcher.replaceAll(java.util.regex.Matcher.quoteReplacement(value));
    }

    /** 取值时忽略大小写：历史数据里可能存成 bookingNo，字典/抽取统一成了 bookingno */
    private String valueOf(Map<String, String> values, String fieldKey) {
        if (fieldKey == null || fieldKey.isBlank()) {
            return null;
        }
        String normalized = DirectionResolver.normalizeKey(fieldKey);
        String direct = values.get(normalized);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (DirectionResolver.normalizeKey(entry.getKey()).equals(normalized)) {
                return entry.getValue();
            }
        }
        return null;
    }

}





