package com.example.oa.business.document.service;

import com.deepoove.poi.XWPFTemplate;
import com.deepoove.poi.config.Configure;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 渲染：把字段值写回模板。
 * <p>
 * 缺值处理：poi-tl 默认把未提供的键渲染成空串，正式公文里这等于"悄悄漏填"。
 * 这里改为把 `${key}` 原样留在文档里，让人一眼看到哪个字段没填。
 * <p>
 * 目前只产出 docx；PDF 需要 Gotenberg，放在 M3 与盖章一起做。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RenderService {

    private final DocExtractTaskMapper taskMapper;
    private final TemplateService templateService;
    private final ExtractService extractService;
    private final FileStorageService fileStorageService;
    private final PdfConvertService pdfConvertService;

    public DocFile render(Long taskId, String format) throws Exception {
        String fmt = format == null || format.isBlank() ? "docx" : format.toLowerCase();
        if (!"docx".equals(fmt) && !"pdf".equals(fmt)) {
            throw new BusinessException("暂不支持 format=" + fmt + "，可选 docx / pdf");
        }

        DocExtractTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在: " + taskId);
        }
        if (!DocExtractTask.SUCCESS.equals(task.getStatus())) {
            throw new BusinessException("任务未成功，不能渲染: " + task.getStatus());
        }

        DocTemplate template = templateService.require(task.getTemplateId());
        DocFile templateFile = fileStorageService.require(template.getDocxFileId());
        Map<String, String> values = extractService.valuesOf(taskId);

        byte[] docx;
        try (InputStream in = Files.newInputStream(fileStorageService.pathOf(templateFile))) {
            docx = renderToBytes(in, values);
        }

        // 同一任务多次生成要能区分（内容可能不同），文件名带生成时间
        String stamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("MMdd-HHmmss"));
        String baseName = (template.getName() == null ? "generated" : template.getName())
                + "-" + taskId + "-" + stamp;
        if ("pdf".equals(fmt)) {
            byte[] pdf = pdfConvertService.docxToPdf(docx, baseName + ".docx");
            return fileStorageService.store(pdf, baseName + ".pdf", "application/pdf", "generated");
        }

        return fileStorageService.store(docx, baseName + ".docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "generated");
    }

    /**
     * 纯函数式渲染，便于单测：模板流 + 字段值 + 模板所需键 → docx 字节。
     * <p>
     * poi-tl 的默认文法不是 {@code ${}}，这里显式指定，与 PlaceholderParser 保持一致。
     * <p>
     * 未取到值的字段<b>不保留占位符</b>：成品里出现 {@code ${contractNo}} 是不可接受的，
     * 漏填要让用户在生成前的校对台看见（前端会提示未识别数量），而不是印在文件上。
     */
    static byte[] renderToBytes(InputStream templateIn, Map<String, String> values) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.putAll(values);
        Configure configure = Configure.builder()
                .buildGramer("${", "}")
                .build();
        try (InputStream in = templateIn;
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFTemplate tpl = XWPFTemplate.compile(in, configure).render(data);
            try {
                tpl.write(out);
            } finally {
                tpl.close();
            }
            return out.toByteArray();
        }
    }
}
