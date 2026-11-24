package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocExtractResult;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.DirectionResolver;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.extract.DocModel;
import com.example.oa.business.document.extract.ParagraphFieldExtractor;
import com.example.oa.business.document.extract.RuleFieldExtractor;
import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.mapper.DocExtractResultMapper;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.example.oa.business.document.vo.ExtractItemVO;
import com.example.oa.business.document.vo.ExtractResultVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 抽取编排。
 * <p>
 * 全链路不依赖模型：解析网格 → 判方向 → 规则抽取 → 落库。
 * 落库时保证"名录完整性"：模板需要的每个字段都有一行，命中为 MATCHED，未命中为 UNRECOGNIZED。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExtractService {

    public static final String EXTRACTOR_VERSION = "docx-grid-v1.0";
    public static final String MODE_RULE_BASED = "RULE_BASED";

    private final DocExtractTaskMapper taskMapper;
    private final DocExtractResultMapper resultMapper;
    private final DocFieldDictMapper fieldDictMapper;
    private final FileStorageService fileStorageService;
    private final TemplateService templateService;
    private final DocGridParser gridParser;
    private final DirectionResolver directionResolver;
    private final RuleFieldExtractor ruleFieldExtractor;
    private final ParagraphFieldExtractor paragraphFieldExtractor;
    private final ObjectMapper objectMapper;

    @Transactional
    public ExtractResultVO extract(Long fileId, Long templateId, String operatorId) throws IOException {
        DocFile file = fileStorageService.require(fileId);
        DocTemplate template = templateService.require(templateId);
        String docType = template.getDocType();

        String idemKey = FileStorageService.sha256OfText(
                file.getSha256() + "|" + docType + "|" + templateId);
        DocExtractTask existing = taskMapper.selectOne(
                new LambdaQueryWrapper<DocExtractTask>().eq(DocExtractTask::getIdemKey, idemKey));
        if (existing != null) {
            log.debug("命中幂等键，复用任务 {}", existing.getId());
            return toVO(existing, template);
        }

        long start = System.currentTimeMillis();
        DocExtractTask task = new DocExtractTask();
        task.setFileId(fileId);
        task.setDocType(docType);
        task.setTemplateId(templateId);
        task.setStatus(DocExtractTask.PROCESSING);
        task.setIdemKey(idemKey);
        task.setCreatedBy(operatorId);
        task.setCreatedAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.insert(task);

        try {
            DocModel model;
            try (InputStream in = Files.newInputStream(fileStorageService.pathOf(file))) {
                model = gridParser.parseAll(in);
            }
            List<GridTable> tables = model.getTables();

            Map<String, DocFieldDict> dict = loadDict(docType);
            List<String> fieldKeys = templateService.fieldKeysOf(template);
            List<FieldSpec> specs = buildSpecs(fieldKeys, dict);

            Set<String> knownLabels = new LinkedHashSet<>();
            specs.forEach(s -> knownLabels.addAll(s.getLabels()));
            directionResolver.resolveAll(tables, knownLabels);

            // 先按表格抽；表格抽不到的，再用段落式表单补（托书、切结书一类没有表格）
            List<FieldHit> hits = new ArrayList<>(ruleFieldExtractor.extract(tables, specs));
            Set<String> matched = hits.stream().map(FieldHit::getFieldKey).collect(Collectors.toSet());
            List<FieldSpec> missing = specs.stream()
                    .filter(s -> !matched.contains(s.getKey()))
                    .toList();
            if (!missing.isEmpty() && !model.getParagraphs().isEmpty()) {
                hits.addAll(paragraphFieldExtractor.extract(model.getParagraphs(), missing));
            }
            Map<String, FieldHit> hitMap = hits.stream()
                    .collect(Collectors.toMap(FieldHit::getFieldKey, h -> h, (a, b) -> a));

            // 每条结果都带同样的文本指纹，保证换机器重跑可比对
            StringBuilder textForHash = new StringBuilder();
            tables.forEach(t -> t.getCells().forEach(c -> textForHash.append(c.getText()).append('\u0001')));
            model.getParagraphs().forEach(p -> textForHash.append(p.getText()).append('\u0001'));
            String textHash = FileStorageService.sha256OfText(textForHash.toString());

            for (FieldSpec spec : specs) {
                DocExtractResult row = new DocExtractResult();
                row.setTaskId(task.getId());
                row.setFieldKey(spec.getKey());
                row.setPage(1);
                row.setSpan(1);
                row.setRowSpan(1);
                row.setExtractorVersion(EXTRACTOR_VERSION);
                row.setExtractionMode(MODE_RULE_BASED);
                row.setTextHash(textHash);
                row.setCreatedAt(LocalDateTime.now());

                FieldHit hit = hitMap.get(spec.getKey());
                if (hit != null) {
                    row.setQuote(hit.getQuote());
                    row.setT(hit.getTableIndex());
                    row.setR(hit.getRow());
                    row.setC(hit.getCol());
                    row.setSpan(hit.getSpan());
                    row.setRowSpan(hit.getRowSpan());
                    row.setConfidence(BigDecimal.valueOf(hit.getConfidence()));
                    row.setStatus(DocExtractResult.MATCHED);
                } else {
                    row.setStatus(DocExtractResult.UNRECOGNIZED);
                }
                resultMapper.insert(row);
            }

            task.setStatus(DocExtractTask.SUCCESS);
            task.setCostMs(System.currentTimeMillis() - start);
            task.setUpdatedAt(LocalDateTime.now());
            taskMapper.updateById(task);
        } catch (RuntimeException | IOException e) {
            task.setStatus(DocExtractTask.FAILED);
            task.setErrorMsg(trim(e.getMessage(), 480));
            task.setCostMs(System.currentTimeMillis() - start);
            task.setUpdatedAt(LocalDateTime.now());
            taskMapper.updateById(task);
            throw e;
        }

        return toVO(task, template);
    }

    public ExtractResultVO load(Long taskId, Long templateId) {
        DocExtractTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new com.example.oa.common.exception.BusinessException("任务不存在: " + taskId);
        }
        DocTemplate template = templateService.require(templateId == null ? task.getTemplateId() : templateId);
        return toVO(task, template);
    }

    /** 校对：改值。只允许改 quote，未识别字段也可以直接补值。 */
    @Transactional
    public ExtractResultVO updateValue(Long taskId, String fieldKey, String quote, Long templateId) {
        DocExtractResult row = resultMapper.selectOne(new LambdaQueryWrapper<DocExtractResult>()
                .eq(DocExtractResult::getTaskId, taskId)
                .eq(DocExtractResult::getFieldKey, fieldKey));
        if (row == null) {
            throw new com.example.oa.common.exception.BusinessException("字段不存在: " + fieldKey);
        }
        boolean blank = quote == null || quote.isBlank();
        row.setQuote(blank ? null : quote.trim());
        row.setStatus(blank ? DocExtractResult.UNRECOGNIZED : DocExtractResult.MATCHED);
        if (blank) {
            row.setT(null);
            row.setR(null);
            row.setC(null);
            row.setConfidence(null);
        } else {
            row.setConfidence(BigDecimal.valueOf(1.0));
        }
        resultMapper.updateById(row);
        return load(taskId, templateId);
    }

    /** 取模板对应的字段值映射，供渲染使用 */
    public Map<String, String> valuesOf(Long taskId) {
        List<DocExtractResult> rows = resultMapper.selectList(new LambdaQueryWrapper<DocExtractResult>()
                .eq(DocExtractResult::getTaskId, taskId));
        Map<String, String> values = new LinkedHashMap<>();
        for (DocExtractResult row : rows) {
            if (DocExtractResult.MATCHED.equals(row.getStatus()) && row.getQuote() != null) {
                values.put(row.getFieldKey(), row.getQuote());
            }
        }
        return values;
    }

    private ExtractResultVO toVO(DocExtractTask task, DocTemplate template) {
        List<DocExtractResult> rows = resultMapper.selectList(new LambdaQueryWrapper<DocExtractResult>()
                .eq(DocExtractResult::getTaskId, task.getId())
                .orderByAsc(DocExtractResult::getId));

        Map<String, DocFieldDict> dict = loadDict(task.getDocType());

        ExtractResultVO vo = new ExtractResultVO();
        vo.setTaskId(task.getId());
        vo.setFileId(task.getFileId());
        vo.setTemplateId(task.getTemplateId());
        vo.setDocType(task.getDocType());
        vo.setStatus(task.getStatus());
        vo.setExtractorVersion(EXTRACTOR_VERSION);
        vo.setExtractionMode(MODE_RULE_BASED);

        for (DocExtractResult row : rows) {
            ExtractItemVO item = new ExtractItemVO();
            item.setFieldKey(row.getFieldKey());
            DocFieldDict d = dict.get(row.getFieldKey());
            item.setLabel(d != null ? d.getLabel() : row.getFieldKey());
            item.setQuote(row.getQuote());
            item.setStatus(row.getStatus());
            item.setPage(row.getPage());
            item.setT(row.getT());
            item.setR(row.getR());
            item.setC(row.getC());
            item.setSpan(row.getSpan());
            item.setRowSpan(row.getRowSpan());
            item.setConfidence(row.getConfidence() == null ? null : row.getConfidence().doubleValue());
            item.setRejectReason(row.getRejectReason());
            vo.getItems().add(item);
            if (DocExtractResult.UNRECOGNIZED.equals(row.getStatus())) {
                vo.getUnrecognized().add(row.getFieldKey());
            }
        }
        if (!rows.isEmpty()) {
            vo.setTextHash(rows.get(0).getTextHash());
        }
        vo.setTemplateId(template.getId());
        vo.setNotice(noticeOf(rows));
        return vo;
    }

    /** 全未识别时给出提示，避免"识别完成 0 个字段"被误读成文件里没有内容 */
    private String noticeOf(List<DocExtractResult> rows) {
        if (rows.isEmpty()) {
            return "文档中没有可抽取的内容";
        }
        boolean anyMatched = rows.stream().anyMatch(r -> DocExtractResult.MATCHED.equals(r.getStatus()));
        return anyMatched ? null : "文档已解析，但没有匹配到模板所需字段，请检查模板占位符与字段字典";
    }

    private Map<String, DocFieldDict> loadDict(String docType) {
        List<DocFieldDict> list = fieldDictMapper.selectList(new LambdaQueryWrapper<DocFieldDict>()
                .eq(DocFieldDict::getDocType, docType));
        Map<String, DocFieldDict> map = new LinkedHashMap<>();
        list.forEach(d -> map.put(d.getFieldKey(), d));
        return map;
    }

    private List<FieldSpec> buildSpecs(List<String> fieldKeys, Map<String, DocFieldDict> dict) {
        List<FieldSpec> specs = new ArrayList<>();
        for (String key : fieldKeys) {
            DocFieldDict d = dict.get(key);
            Set<String> labels = new LinkedHashSet<>();
            if (d != null) {
                labels.addAll(parseSynonyms(d.getSynonyms()));
                if (d.getLabel() != null && !d.getLabel().isBlank()) {
                    labels.add(d.getLabel());
                }
            }
            labels.add(key);
            specs.add(new FieldSpec(key, labels));
        }
        return specs;
    }

    private List<String> parseSynonyms(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (IOException e) {
            log.warn("同义词解析失败: {}", json);
            return List.of();
        }
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
