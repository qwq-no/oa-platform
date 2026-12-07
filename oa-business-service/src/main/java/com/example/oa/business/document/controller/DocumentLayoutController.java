package com.example.oa.business.document.controller;

import com.example.oa.business.document.dto.RenderValuesRequest;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.service.FileStorageService;
import com.example.oa.business.document.service.LayoutService;
import com.example.oa.business.document.service.DocFieldDictService;
import com.example.oa.business.document.service.TemplateDetectService;
import com.example.oa.business.document.service.TemplateService;
import com.example.oa.business.document.vo.DictCopyResultVO;
import com.example.oa.business.document.vo.FileVO;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模板字段绑定（定位框）与按绑定生成。
 * <p>
 * 前端「字段标注」页签读 {@code /grid} 拿到所有单元格坐标，再把字段绑到某个 {@code t/r/c} 上。
 */
@Slf4j
@RestController
@RequestMapping("/document")
@RequiredArgsConstructor
public class DocumentLayoutController {

    private final LayoutService layoutService;
    private final TemplateService templateService;
    private final FileStorageService fileStorageService;
    private final DocGridParser gridParser;
    private final TemplateDetectService detectService;
    private final DocFieldDictService dictService;

    /** 当前模板的绑定列表 */
    @RequirePermission("document:use")
    @GetMapping("/templates/{templateId}/layout-fields")
    public Result<List<DocLayoutField>> list(@PathVariable Long templateId) {
        return Result.success(layoutService.list(templateId));
    }

    /** 规则自动识别：占位符 + "标签|空格" 成对结构，并带出附近样式 */
    @RequirePermission("seal:manage")
    @PostMapping("/templates/{templateId}/layout-fields/detect")
    public Result<List<DocLayoutField>> detect(@PathVariable Long templateId) throws Exception {
        return Result.success(detectService.detect(templateId));
    }

    /** 整表保存（前端一次提交所有框） */
    @RequirePermission("seal:manage")
    @PutMapping("/templates/{templateId}/layout-fields")
    public Result<List<DocLayoutField>> saveAll(@PathVariable Long templateId,
                                                @RequestBody List<DocLayoutField> fields) {
        return Result.success(layoutService.saveAll(templateId, fields));
    }

    @RequirePermission("seal:manage")
    @DeleteMapping("/layout-fields/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        layoutService.delete(id);
        return Result.success();
    }

    /**
     * 从源模板复制字典到本模板（B25）。
     * <p>
     * 逐条确认：{@code selectedIds} 是用户勾中的源行 id；{@code confirm=true} 才执行，
     * 少了 confirm 会被拒（这是任务书要求的"需要用户点一次同意"）。
     */
    @RequirePermission("document:extract")
    @PostMapping("/templates/{templateId}/dict/copy-from/{sourceId}")
    public Result<DictCopyResultVO> copyDict(@PathVariable Long templateId,
                                             @PathVariable Long sourceId,
                                             @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> payload = body == null ? Map.of() : body;
        List<Long> selectedIds = new ArrayList<>();
        if (payload.get("selectedIds") instanceof List<?> raw) {
            for (Object item : raw) {
                if (item instanceof Number number) {
                    selectedIds.add(number.longValue());
                } else if (item != null && !String.valueOf(item).isBlank()) {
                    selectedIds.add(Long.valueOf(String.valueOf(item).trim()));
                }
            }
        }
        Object confirm = payload.get("confirm");
        boolean confirmed = Boolean.TRUE.equals(confirm)
                || (confirm != null && "true".equalsIgnoreCase(String.valueOf(confirm).trim()));
        return Result.success(dictService.copyFrom(templateId, sourceId, selectedIds, confirmed));
    }

    /** 模板底稿的网格：所有单元格的 t/r/c 与文本，供前端点选绑定 */
    @RequirePermission("document:use")
    @GetMapping("/templates/{templateId}/grid")
    public Result<List<Map<String, Object>>> grid(@PathVariable Long templateId) throws Exception {
        DocTemplate template = templateService.require(templateId);
        DocFile file = fileStorageService.require(template.getDocxFileId());
        List<GridTable> tables;
        try (InputStream in = Files.newInputStream(fileStorageService.pathOf(file))) {
            tables = gridParser.parse(in);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (GridTable table : tables) {
            for (GridCell cell : table.getCells()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("t", table.getIndex());
                item.put("r", cell.getRow());
                item.put("c", cell.getCol());
                item.put("span", cell.getSpan());
                item.put("rowSpan", cell.getRowSpan());
                item.put("text", cell.getText());
                result.add(item);
            }
        }
        return Result.success(result);
    }

    /** 按绑定生成：docx 只应用单元格绑定，pdf 额外应用坐标框 */
    @RequirePermission("document:extract")
    @PostMapping("/layout/render")
    public Result<FileVO> render(@RequestParam Long taskId,
                                 @RequestParam(defaultValue = "pdf") String format) throws Exception {
        return Result.success(toVO(layoutService.render(taskId, format)));
    }

    /**
     * 无源渲染（B34）：不传单证、不建任务，直接把值按绑定写进模板。
     * <p>
     * 与 {@code /layout/render} 同一段渲染主体，区别只是值从请求体来（而不是从抽取任务来）。
     */
    @RequirePermission("document:extract")
    @PostMapping("/render-values")
    public Result<FileVO> renderValues(@RequestBody RenderValuesRequest request) throws Exception {
        if (request == null || request.getTemplateId() == null) {
            throw new BusinessException("templateId 不能为空");
        }
        return Result.success(toVO(layoutService.renderWithValues(request.getTemplateId(),
                request.getValues(), request.getFormat())));
    }

    private FileVO toVO(DocFile file) {
        FileVO vo = new FileVO();
        vo.setId(file.getId());
        vo.setFileName(file.getFileName());
        vo.setSha256(file.getSha256());
        vo.setSizeBytes(file.getSizeBytes());
        vo.setMime(file.getMime());
        vo.setDownloadUrl("/api/document/files/" + file.getId() + "/download");
        return vo;
    }
}

