package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.extract.DirectionResolver;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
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
 */
@Service
@RequiredArgsConstructor
public class DocFieldDictService {

    private final DocFieldDictMapper dictMapper;
    private final ObjectMapper objectMapper;

    public List<DocFieldDict> list(String docType) {
        return dictMapper.selectList(new LambdaQueryWrapper<DocFieldDict>()
                .eq(DocFieldDict::getDocType, docType)
                .orderByAsc(DocFieldDict::getSortNo)
                .orderByAsc(DocFieldDict::getId));
    }

    /** 新增或更新一个字段（按 docType + fieldKey 唯一） */
    public DocFieldDict save(Map<String, Object> body) {
        String docType = str(body.get("docType"));
        String fieldKey = DirectionResolver.normalizeKey(str(body.get("fieldKey")));
        if (docType == null || fieldKey == null || fieldKey.isEmpty()) {
            throw new BusinessException("docType 和 fieldKey 不能为空");
        }
        DocFieldDict dict = dictMapper.selectOne(new LambdaQueryWrapper<DocFieldDict>()
                .eq(DocFieldDict::getDocType, docType)
                .eq(DocFieldDict::getFieldKey, fieldKey));
        boolean isNew = dict == null;
        if (isNew) {
            dict = new DocFieldDict();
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
            long count = dictMapper.selectCount(new LambdaQueryWrapper<DocFieldDict>()
                    .eq(DocFieldDict::getDocType, docType));
            dict.setSortNo((int) count + 1);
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

    // ---------- 小工具 ----------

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

    private String str(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }
}
