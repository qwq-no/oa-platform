package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.DirectionResolver;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.business.document.vo.DictCopyResultVO;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 字段字典维护。
 * <p>
 * 别名（synonyms）是业务知识，只有用户自己知道"这份文件里这格叫什么"，
 * 所以做成可维护的，而不是写死在代码或种子数据里。
 * <p>
 * 字段键与别名一律小写：单证里 pol / POL 混写会变成两条互不相认的字典项。
 * <p>
 * B25 起字典属于<b>模板</b>（别名有语境，同一个词在不同文件里近义词不同）：
 * <ul>
 *   <li>{@code template_id} 有值 = 该模板自己的字典，识别与抽取只用它；</li>
 *   <li>{@code template_id IS NULL} = 种子行，只供新建模板复制，不参与匹配；</li>
 *   <li>唯一键 {@code (template_id, field_key)}，所以不同模板可以有同名键、各自的别名。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocFieldDictService {

    private final DocFieldDictMapper dictMapper;
    private final DocTemplateMapper templateMapper;
    private final DocLayoutFieldMapper layoutFieldMapper;
    private final ObjectMapper objectMapper;

    /**
     * 模板的字典；{@code templateId} 为空时退回旧的 docType 口径（种子行）。
     * <p>
     * 两个都不给就报错——静默返回空列表会让"字典丢了"变成难查的故障。
     */
    public List<DocFieldDict> list(Long templateId, String docType) {
        if (templateId != null) {
            return dictMapper.selectByTemplateId(templateId);
        }
        String type = str(docType);
        if (type == null) {
            throw new BusinessException("templateId 与 docType 至少给一个");
        }
        return dictMapper.selectSeedsByDocType(type);
    }

    /**
     * 新增或更新一个字段。
     * <p>
     * 带 {@code templateId} 时按 {@code templateId + fieldKey} 唯一；
     * 只带 {@code docType} 时按种子行（{@code template_id IS NULL}）唯一，兼容旧前端。
     */
    @Transactional
    public DocFieldDict save(Map<String, Object> body) {
        Long templateId = toLong(body.get("templateId"));
        String docType = str(body.get("docType"));
        String fieldKey = DirectionResolver.normalizeKey(str(body.get("fieldKey")));
        if (fieldKey == null || fieldKey.isEmpty()) {
            throw new BusinessException("fieldKey 不能为空");
        }
        if (templateId == null && docType == null) {
            throw new BusinessException("templateId 与 docType 至少给一个");
        }

        DocFieldDict dict;
        if (templateId != null) {
            DocTemplate template = templateMapper.selectById(templateId);
            if (template == null) {
                throw new BusinessException("模板不存在: " + templateId);
            }
            if (docType == null) {
                docType = template.getDocType();
            }
            dict = dictMapper.selectByTemplateAndKey(templateId, fieldKey);
        } else {
            dict = dictMapper.selectSeedByDocTypeAndKey(docType, fieldKey);
        }

        boolean isNew = dict == null;
        if (isNew) {
            dict = new DocFieldDict();
            dict.setTemplateId(templateId);
            dict.setDocType(docType);
            dict.setFieldKey(fieldKey);
            dict.setCreatedAt(LocalDateTime.now());
        }
        if (body.get("label") != null) {
            dict.setLabel(str(body.get("label")));
        }
        if (body.get("synonyms") != null) {
            dict.setSynonyms(toJson(lowerAll(toStringList(body.get("synonyms")))));
        }
        if (body.get("valueType") != null) {
            dict.setValueType(str(body.get("valueType")));
        }
        if (body.get("sample") != null) {
            dict.setSample(str(body.get("sample")));
        }
        if (dict.getSortNo() == null) {
            dict.setSortNo(nextSortNo(templateId, docType));
        }
        if (isNew) {
            dictMapper.insert(dict);
        } else {
            dictMapper.updateById(dict);
        }
        return dict;
    }

    /** 追加一个别名（学到新写法时用） */
    public DocFieldDict addAlias(Long id, Map<String, Object> body) {
        DocFieldDict dict = dictMapper.selectById(id);
        if (dict == null) {
            throw new BusinessException("字段不存在: " + id);
        }
        List<String> alternatives = toStringList(body.get("alias"));
        for (String alias : alternatives) {
            if (alias == null || alias.isBlank()) {
                continue;
            }
            dict.setSynonyms(appendSynonym(dict.getSynonyms(), DirectionResolver.normalizeKey(alias)));
        }
        dictMapper.updateById(dict);
        return dict;
    }

    public void delete(Long id) {
        dictMapper.deleteById(id);
    }

    /**
     * 从源模板复制字典到目标模板（B25）。
     * <p>
     * 口径（用户已定）：<b>逐条确认</b>，不做"一键全复制"——{@code selectedIds} 是用户勾中的源行 id；
     * {@code confirm=false} 直接拒绝，接口由前端传 {@code confirm=true} 才执行。
     * <p>
     * "字段名完全一致才复制"的比对基准是<b>目标模板的字段名</b>：
     * 字典行（{@code label}）∪ 该模板识别出的字段（{@code doc_layout_field.label}）。
     * 只比字典行不够——新建模板通常还没有字典行，那样永远复制 0 条。
     * <ul>
     *   <li>目标已有同名字段：只把别名并进去（merged），不再插一条重复字段；</li>
     *   <li>目标没有同名字段但字段名对得上：整条复制（copied，别名一并带过去）；</li>
     *   <li>字段名对不上，或同键但不同名（唯一键会冲突）：跳过（skipped）。</li>
     * </ul>
     */
    @Transactional
    public DictCopyResultVO copyFrom(Long targetTemplateId, Long sourceTemplateId,
                                     List<Long> selectedIds, boolean confirm) {
        if (!confirm) {
            throw new BusinessException("复制字典需要用户确认：请传 confirm=true");
        }
        if (targetTemplateId == null || sourceTemplateId == null) {
            throw new BusinessException("targetTemplateId 与 sourceTemplateId 不能为空");
        }
        if (targetTemplateId.equals(sourceTemplateId)) {
            throw new BusinessException("源模板与目标模板不能相同");
        }
        DocTemplate target = templateMapper.selectById(targetTemplateId);
        if (target == null) {
            throw new BusinessException("模板不存在: " + targetTemplateId);
        }
        DocTemplate source = templateMapper.selectById(sourceTemplateId);
        if (source == null) {
            throw new BusinessException("模板不存在: " + sourceTemplateId);
        }

        DictCopyResultVO result = new DictCopyResultVO();
        result.setTargetTemplateId(targetTemplateId);
        result.setSourceTemplateId(sourceTemplateId);
        if (selectedIds == null || selectedIds.isEmpty()) {
            log.info("复制字典：目标 {} 源 {}，未选择任何条目，跳过", targetTemplateId, sourceTemplateId);
            return result;
        }
        Set<Long> selected = new LinkedHashSet<>(selectedIds);

        List<DocFieldDict> targetRows = new ArrayList<>(dictMapper.selectByTemplateId(targetTemplateId));
        Map<String, DocFieldDict> targetByKey = new LinkedHashMap<>();
        Map<String, DocFieldDict> targetByLabel = new LinkedHashMap<>();
        for (DocFieldDict row : targetRows) {
            targetByKey.putIfAbsent(DirectionResolver.normalizeKey(row.getFieldKey()), row);
            String label = DirectionResolver.normalizeLabel(row.getLabel());
            if (!label.isEmpty()) {
                targetByLabel.putIfAbsent(label, row);
            }
        }

        Set<String> targetFieldLabels = new LinkedHashSet<>(targetByLabel.keySet());
        for (DocLayoutField field : layoutFieldMapper.selectList(
                new LambdaQueryWrapper<DocLayoutField>().eq(DocLayoutField::getTemplateId, targetTemplateId))) {
            String label = DirectionResolver.normalizeLabel(field.getLabel());
            if (!label.isEmpty()) {
                targetFieldLabels.add(label);
            }
        }

        int sortNo = targetRows.size();
        for (DocFieldDict src : dictMapper.selectByTemplateId(sourceTemplateId)) {
            if (!selected.contains(src.getId())) {
                continue;
            }
            String label = DirectionResolver.normalizeLabel(src.getLabel());
            String key = DirectionResolver.normalizeKey(src.getFieldKey());
            if (label.isEmpty() || key.isEmpty()) {
                result.setSkipped(result.getSkipped() + 1);
                result.getSkippedIds().add(src.getId());
                continue;
            }
            DocFieldDict sameLabel = targetByLabel.get(label);
            if (sameLabel != null) {
                sameLabel.setSynonyms(unionSynonyms(sameLabel.getSynonyms(), src.getSynonyms()));
                dictMapper.updateById(sameLabel);
                result.setMerged(result.getMerged() + 1);
                result.getCopiedIds().add(src.getId());
                continue;
            }
            if (targetByKey.containsKey(key) || !targetFieldLabels.contains(label)) {
                result.setSkipped(result.getSkipped() + 1);
                result.getSkippedIds().add(src.getId());
                continue;
            }
            DocFieldDict copy = new DocFieldDict();
            copy.setTemplateId(targetTemplateId);
            copy.setDocType(target.getDocType());
            copy.setFieldKey(key);
            copy.setLabel(src.getLabel());
            copy.setSynonyms(unionSynonyms(null, src.getSynonyms()));
            copy.setValueType(src.getValueType());
            copy.setFormatRule(src.getFormatRule());
            copy.setSample(src.getSample());
            copy.setRequired(src.getRequired());
            copy.setSortNo(++sortNo);
            copy.setCreatedAt(LocalDateTime.now());
            dictMapper.insert(copy);
            targetByKey.put(key, copy);
            targetByLabel.put(label, copy);
            result.setCopied(result.getCopied() + 1);
            result.getCopiedIds().add(src.getId());
        }
        log.info("复制字典：目标 {} ← 源 {}，选中 {} 条，新插 {} / 并入 {} / 跳过 {}",
                targetTemplateId, sourceTemplateId, selected.size(),
                result.getCopied(), result.getMerged(), result.getSkipped());
        return result;
    }

    // ---------- 小工具 ----------

    private int nextSortNo(Long templateId, String docType) {
        if (templateId != null) {
            return dictMapper.selectByTemplateId(templateId).size() + 1;
        }
        return dictMapper.selectSeedsByDocType(docType).size() + 1;
    }

    /** 合并别名：保留目标侧顺序，再补源侧的，重复不追加。 */
    private String unionSynonyms(String targetJson, String sourceJson) {
        Set<String> merged = new LinkedHashSet<>(parseSynonymList(targetJson));
        merged.addAll(parseSynonymList(sourceJson));
        return toJson(new ArrayList<>(merged));
    }

    private List<String> lowerAll(List<String> list) {
        Set<String> out = new LinkedHashSet<>();
        for (String s : list) {
            String key = DirectionResolver.normalizeKey(s);
            if (!key.isEmpty()) {
                out.add(key);
            }
        }
        return new ArrayList<>(out);
    }

    private String appendSynonym(String json, String alias) {
        List<String> list = new ArrayList<>(parseSynonymList(json));
        if (list.stream().noneMatch(a -> a.equalsIgnoreCase(alias))) {
            list.add(alias);
        }
        return toJson(list);
    }

    private Set<String> parseSynonymList(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashSet<>();
        }
        try {
            return new LinkedHashSet<>(objectMapper.readValue(json, new TypeReference<List<String>>() {
            }));
        } catch (Exception e) {
            return new LinkedHashSet<>();
        }
    }

    private String toJson(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<String> toStringList(Object value) {
        if (value instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object item : list) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return out;
        }
        if (value == null) {
            return List.of();
        }
        String text = String.valueOf(value);
        List<String> out = new ArrayList<>();
        for (String part : text.split("[,，;；\\n]")) {
            if (!part.isBlank()) {
                out.add(part.trim());
            }
        }
        return out;
    }

    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException e) {
            throw new BusinessException("templateId 不是数字: " + text);
        }
    }

    private String str(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }
}
