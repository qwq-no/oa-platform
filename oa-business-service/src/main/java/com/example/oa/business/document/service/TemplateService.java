package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocExtractResult;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.PlaceholderParser;
import com.example.oa.business.document.mapper.DocExtractResultMapper;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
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
    private final DocSealSchemeMapper schemeMapper;
    private final DocSealSchemeItemMapper schemeItemMapper;
    private final DocLayoutFieldMapper layoutFieldMapper;
    private final DocExtractTaskMapper taskMapper;
    private final DocExtractResultMapper resultMapper;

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

    /**
     * 物理删除模板并级联清理它的子树：方案条目 → 方案 → 布局字段 → 抽取结果 → 抽取任务 → 模板。
     * <p>
     * 不做软删：软删之后 {@code require(id)} 仍能取到，等于没删干净，而模板的引用面很窄
     * （方案/布局/抽取任务都挂在它下面），物理删更彻底。
     * <p>
     * 子表先按 {@code template_id} 查出自己的 id，再按 id 批量删：比按 {@code template_id}
     * 直接删多一次查询，但删的是「刚才确实读到的那些行」，不会因为 id 类型/条件写错误伤别的模板。
     * <p>
     * <b>底稿文件默认不删</b>：{@code doc_file} 可能被别处引用，删文件是另一批的事
     * （B86 之后由调用方显式传 {@code withFile=true} 才删）；
     * 废弃表 {@code doc_seal_pos} 也不动（老端点已经没人用）。
     */
    @Transactional
    public void delete(Long id) {
        delete(id, false);
    }

    /**
     * 删模板，可选择连底稿文件一起删（B86）。
     * <p>
     * 顺序很重要：先把方案/布局/抽取任务这些<b>引用底稿文件</b>的行清掉，最后才删文件，
     * 否则要么删不掉（被自己的子表挡住），要么留下悬空引用。这里直接调
     * {@link FileStorageService#delete(Long)} 而不是 {@code DocumentFileService}——
     * 守卫是给「单独删文件」用的，模板级联删除时那些引用刚被本方法清干净，再过守卫只会误伤。
     * <p>
     * {@code withFile=true} 只删底稿（{@code docx_file_id}），转换件/盖章件/签章件一概不碰。
     */
    @Transactional
    public void delete(Long id, boolean withFile) {
        DocTemplate template = docTemplateMapper.selectById(id);
        if (template == null) {
            throw new com.example.oa.common.exception.BusinessException("模板不存在: " + id);
        }

        List<DocSealScheme> schemes = schemeMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocSealScheme>()
                        .eq(DocSealScheme::getTemplateId, id));
        List<Long> schemeIds = idsOfSchemes(schemes);
        if (!schemeIds.isEmpty()) {
            // 方案条目挂在 scheme_id 上，主键是 item.id：必须按 scheme_id 先查自己的 id 再按 id 删，
            // 直接把 schemeIds 传给 deleteByIds 会在删 item.id IN schemeIds（B86 修的真 bug，之前一直漏删）
            List<DocSealSchemeItem> items = schemeItemMapper.selectList(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocSealSchemeItem>()
                            .in(DocSealSchemeItem::getSchemeId, schemeIds));
            List<Long> itemIds = new ArrayList<>();
            for (DocSealSchemeItem item : items) {
                itemIds.add(item.getId());
            }
            if (!itemIds.isEmpty()) {
                schemeItemMapper.deleteByIds(itemIds);
            }
            schemeMapper.deleteByIds(schemeIds);
        }

        List<DocLayoutField> fields = layoutFieldMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocLayoutField>()
                        .eq(DocLayoutField::getTemplateId, id));
        List<Long> fieldIds = new ArrayList<>();
        for (DocLayoutField field : fields) {
            fieldIds.add(field.getId());
        }
        if (!fieldIds.isEmpty()) {
            layoutFieldMapper.deleteByIds(fieldIds);
        }

        List<DocExtractTask> tasks = taskMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocExtractTask>()
                        .eq(DocExtractTask::getTemplateId, id));
        List<Long> taskIds = new ArrayList<>();
        for (DocExtractTask task : tasks) {
            taskIds.add(task.getId());
        }
        if (!taskIds.isEmpty()) {
            // 同上：结果是 task_id 上的子行，按 task_id 查出自己的 id 再删（原来错用 taskIds 当结果主键）
            List<DocExtractResult> results = resultMapper.selectList(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DocExtractResult>()
                            .in(DocExtractResult::getTaskId, taskIds));
            List<Long> resultIds = new ArrayList<>();
            for (DocExtractResult result : results) {
                resultIds.add(result.getId());
            }
            if (!resultIds.isEmpty()) {
                resultMapper.deleteByIds(resultIds);
            }
            taskMapper.deleteByIds(taskIds);
        }

        docTemplateMapper.deleteById(id);

        Long docxFileId = template.getDocxFileId();
        boolean fileDeleted = false;
        if (withFile && docxFileId != null) {
            fileStorageService.delete(docxFileId);
            fileDeleted = true;
        }
        log.info("删除模板 {}（{}）：方案 {} 个，布局字段 {} 个，抽取任务 {} 个，底稿文件 {} {}", id, template.getName(),
                schemeIds.size(), fieldIds.size(), taskIds.size(), docxFileId, fileDeleted ? "已删除" : "保留");
    }

    private List<Long> idsOfSchemes(List<DocSealScheme> schemes) {
        List<Long> ids = new ArrayList<>();
        for (DocSealScheme scheme : schemes) {
            ids.add(scheme.getId());
        }
        return ids;
    }
}
