package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.PlaceholderParser;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 模板管理：解析占位符、维护字段映射。
 * <p>
 * 占位符是运行时字段名录的来源——模板要输出什么，就去文档里抽什么。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateService {

    private final DocTemplateMapper docTemplateMapper;
    private final FileStorageService fileStorageService;
    private final ObjectMapper objectMapper;

    @Transactional
    public DocTemplate create(MultipartFile file, String code, String name, String docType, String createdBy)
            throws IOException {
        if (file == null || file.isEmpty()) {
            throw new com.example.oa.common.exception.BusinessException("模板文件为空");
        }
        // 模板名全局唯一：查重放在落盘之前，否则被拒绝的请求会留下孤儿文件
        Long sameName = docTemplateMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocTemplate>()
                        .eq(DocTemplate::getName, name));
        if (sameName != null && sameName > 0) {
            throw new com.example.oa.common.exception.BusinessException("模板名称已存在: " + name);
        }
        DocFile stored = fileStorageService.store(file, "templates", createdBy);

        Set<String> keys;
        try (InputStream in = Files.newInputStream(fileStorageService.pathOf(stored))) {
            keys = PlaceholderParser.parse(in);
        }
        // 现在的主流程是"底稿 + 坐标框"，底稿上不一定有占位符：
        // 没有占位符也允许建模板，字段名录由坐标框上的 fieldKey 决定。
        if (keys.isEmpty()) {
            log.info("模板 {} 没有 ${xxx} 占位符，字段名录将来自坐标框绑定", code);
        }

        // 占位符 → 字段键；M2 先按同名映射，后续可在前端改成显式别名
        Map<String, String> fieldMap = new LinkedHashMap<>();
        for (String key : keys) {
            fieldMap.put(key, key);
        }

        DocTemplate template = new DocTemplate();
        template.setCode(code);
        template.setName(name);
        template.setDocType(docType);
        template.setDocxFileId(stored.getId());
        template.setFieldMap(objectMapper.writeValueAsString(fieldMap));
        template.setStatus(1);
        template.setCreatedBy(createdBy);
        template.setCreatedAt(LocalDateTime.now());
        template.setUpdatedAt(LocalDateTime.now());
        docTemplateMapper.insert(template);
        return template;
    }

    public List<DocTemplate> list(String docType) {
        var query = new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocTemplate>();
        if (docType != null && !docType.isBlank()) {
            query.eq(DocTemplate::getDocType, docType);
        }
        query.eq(DocTemplate::getStatus, 1).orderByDesc(DocTemplate::getId);
        return docTemplateMapper.selectList(query);
    }

    public DocTemplate require(Long id) {
        DocTemplate template = docTemplateMapper.selectById(id);
        if (template == null) {
            throw new com.example.oa.common.exception.BusinessException("模板不存在: " + id);
        }
        return template;
    }

    /** 读取模板里占位符与字段键的映射 */
    public Map<String, String> fieldMapOf(DocTemplate template) {
        try {
            if (template.getFieldMap() == null || template.getFieldMap().isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(template.getFieldMap(),
                    objectMapper.getTypeFactory().constructMapType(LinkedHashMap.class, String.class, String.class));
        } catch (IOException e) {
            throw new com.example.oa.common.exception.BusinessException("模板字段映射解析失败");
        }
    }

    /** 模板需要的字段键列表（去重、保持顺序） */
    public List<String> fieldKeysOf(DocTemplate template) {
        return new ArrayList<>(new LinkedHashSet<>(fieldMapOf(template).values()));
    }
}
