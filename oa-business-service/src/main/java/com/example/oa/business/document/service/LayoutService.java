package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.render.DocxCellWriter;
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
            field.setBindType(DocLayoutField.BIND_CELL.equals(field.getBindType())
                    ? DocLayoutField.BIND_CELL : DocLayoutField.BIND_BOX);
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
        String fmt = format == null || format.isBlank() ? "pdf" : format.toLowerCase();
        DocExtractTask task = extractTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在: " + taskId);
        }
        DocTemplate template = templateService.require(task.getTemplateId());
        List<DocLayoutField> fields = list(template.getId());
        if (fields.isEmpty()) {
            throw new BusinessException("模板还没有字段绑定，请先在设置里标注");
        }

        Map<String, String> values = extractService.valuesOf(taskId);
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

        // 1.5) 底稿里若还留着 ${占位符}，一并渲染：允许"标了的用框、没标的用占位符"混用，
        //      未取到值的仍保留 ${key}，不会渲染成空白。
        List<String> placeholderKeys = templateService.fieldKeysOf(template);
        if (!placeholderKeys.isEmpty()) {
            docx = RenderService.renderToBytes(new ByteArrayInputStream(docx), values, placeholderKeys);
        }

        String baseName = (template.getName() == null ? "layout" : template.getName()) + "-" + taskId;
        if ("docx".equals(fmt)) {
            return fileStorageService.store(docx, baseName + ".docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "generated");
        }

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
                    .build());
        }
        if (!boxes.isEmpty()) {
            pdf = pdfLayoutRenderer.render(pdf, boxes);
        }

        return fileStorageService.store(pdf, baseName + ".pdf", "application/pdf", "generated");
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
            String value = field.getFieldKey() == null ? null : values.get(field.getFieldKey());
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
        String token = "${" + field.getFieldKey() + "}";
        if (!tpl.contains(token)) {
            return tpl;
        }
        String value = values.get(field.getFieldKey());
        if (value == null || value.isBlank()) {
            return "";
        }
        return tpl.replace(token, value);
    }

}





