package com.example.oa.business.document.controller;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.service.ExtractService;
import com.example.oa.business.document.service.DocumentAccessGuard;
import com.example.oa.business.document.service.DocumentFileService;
import com.example.oa.business.document.service.FileStorageService;
import com.example.oa.business.document.service.PreviewService;
import com.example.oa.business.document.service.RenderService;
import com.example.oa.business.document.service.TemplateService;
import com.example.oa.business.document.vo.ExtractResultVO;
import com.example.oa.business.document.vo.FileVO;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文档模块接口：上传、模板、抽取、校对、渲染。
 */
@Slf4j
@RestController
@RequestMapping("/document")
@RequiredArgsConstructor
public class DocumentController {

    private final FileStorageService fileStorageService;
    private final DocumentFileService documentFileService;
    private final TemplateService templateService;
    private final ExtractService extractService;
    private final RenderService renderService;
    private final DocumentAccessGuard accessGuard;
    private final PreviewService previewService;

    // ---------- 文件 ----------

    @PostMapping("/files")
    public Result<FileVO> upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            return Result.error("文件为空");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!name.endsWith(".docx")) {
            return Result.error("只支持 .docx 文件");
        }
        DocFile stored = fileStorageService.store(file, "uploads", UserContext.getUserId());
        return Result.success(toVO(stored));
    }

    /** 文件页预览（PNG），供前端点击定位与模板缩略图 */
    @RequirePermission("document:use")
    @GetMapping("/files/{id}/preview")
    public void preview(@PathVariable Long id,
                        @RequestParam(defaultValue = "1") int page,
                        jakarta.servlet.http.HttpServletResponse response) throws IOException {
        DocFile file = fileStorageService.require(id);
        accessGuard.check(file);
        byte[] png = previewService.png(file, page);
        response.setContentType("image/png");
        response.setContentLength(png.length);
        response.getOutputStream().write(png);
    }

    /** 文件页数：前端翻页/骑缝校验用；权限与 preview 完全一致 */
    @RequirePermission("document:use")
    @GetMapping("/files/{id}/page-count")
    public Result<Integer> pageCount(@PathVariable Long id) {
        DocFile file = fileStorageService.require(id);
        accessGuard.check(file);
        return Result.success(previewService.pageCount(file));
    }

    @GetMapping("/files/{id}/download")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        DocFile file = fileStorageService.require(id);
        accessGuard.check(file);
        Path path = fileStorageService.pathOf(file);
        Resource resource = new UrlResource(path.toUri());
        String encoded = URLEncoder.encode(file.getFileName(), StandardCharsets.UTF_8).replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        response.setContentType(file.getMime() == null ? "application/octet-stream" : file.getMime());
        response.setContentLengthLong(Files.size(path));
        try (var out = response.getOutputStream()) {
            resource.getInputStream().transferTo(out);
        }
    }

    /**
     * 删除文件（B86）：模板底稿 / 抽取任务 / 档案 / 签章记录任一引用就拒绝，见 {@link DocumentFileService}。
     * <p>
     * 注意与 {@code DELETE /templates/{id}?withFile=true} 的分工：模板底稿必须走模板接口，
     * 从这里删会被「该文件是模板底稿」挡住——这不是漏判，是故意让用户先删模板。
     */
    @RequirePermission("document:use")
    @DeleteMapping("/files/{id}")
    public Result<Void> deleteFile(@PathVariable Long id) {
        documentFileService.delete(id);
        return Result.success(null);
    }

    // ---------- 模板 ----------

    @PostMapping("/templates")
    public Result<Map<String, Object>> createTemplate(@RequestParam("file") MultipartFile file,
                                                      @RequestParam String code,
                                                      @RequestParam String name,
                                                      @RequestParam(defaultValue = "CONTRACT") String docType)
            throws IOException {
        DocTemplate template = templateService.create(file, code, name, docType, UserContext.getUserId());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", template.getId());
        body.put("code", template.getCode());
        body.put("name", template.getName());
        body.put("docType", template.getDocType());
        body.put("fieldMap", templateService.fieldMapOf(template));
        return Result.success(body);
    }

    @GetMapping("/templates")
    public Result<List<DocTemplate>> listTemplates(@RequestParam(required = false) String docType) {
        return Result.success(templateService.list(docType));
    }

    /**
     * 物理删除模板并级联清理方案/布局/抽取任务。
     * <p>
     * {@code withFile} 默认 false（B86）：现有调用方行为不变，底稿文件保留；
     * 传 true 才连底稿一起删（只删 {@code docx_file_id} 那一份，转换件/盖章件不碰）。
     */
    @RequirePermission("document:use")
    @DeleteMapping("/templates/{id}")
    public Result<Void> deleteTemplate(@PathVariable Long id,
                                       @RequestParam(defaultValue = "false") boolean withFile) {
        templateService.delete(id, withFile);
        return Result.success(null);
    }

    // ---------- 抽取与校对 ----------

    @RequirePermission("document:extract")
    @PostMapping("/extract")
    public Result<ExtractResultVO> extract(@RequestParam Long fileId,
                                           @RequestParam Long templateId) throws IOException {
        return Result.success(extractService.extract(fileId, templateId, UserContext.getUserId()));
    }

    @GetMapping("/extract/{taskId}")
    public Result<ExtractResultVO> getExtract(@PathVariable Long taskId) {
        return Result.success(extractService.load(taskId, null));
    }

    @PutMapping("/extract/{taskId}/items")
    public Result<ExtractResultVO> updateItem(@PathVariable Long taskId,
                                              @RequestBody Map<String, String> body) {
        String fieldKey = body.get("fieldKey");
        if (fieldKey == null || fieldKey.isBlank()) {
            return Result.error("fieldKey 不能为空");
        }
        return Result.success(extractService.updateValue(taskId, fieldKey, body.get("quote"), null));
    }

    // ---------- 渲染 ----------

    @RequirePermission("document:extract")
    @PostMapping("/render")
    public Result<FileVO> render(@RequestParam Long taskId,
                                 @RequestParam(defaultValue = "docx") String format) throws Exception {
        DocFile generated = renderService.render(taskId, format);
        return Result.success(toVO(generated));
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


