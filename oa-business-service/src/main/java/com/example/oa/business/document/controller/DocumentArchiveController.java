package com.example.oa.business.document.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.document.dto.ArchiveRebuildRequest;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.service.ArchiveService;
import com.example.oa.business.document.service.FileStorageService;
import com.example.oa.business.document.vo.ArchiveVO;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * 档案台账（B63）：检索、详情、下载、撤销、统计、到期扫描、补登记。
 * <p>
 * 权限两道：网关按路径挡 + {@code DocumentPermissionAspect} 防直连 8082。
 */
@RestController
@RequestMapping("/document/archive")
@RequiredArgsConstructor
public class DocumentArchiveController {

    private final ArchiveService archiveService;
    private final FileStorageService fileStorageService;

    @GetMapping
    @RequirePermission("document:archive")
    public Result<IPage<ArchiveVO>> list(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) String category,
                                         @RequestParam(required = false) Integer year,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return Result.success(archiveService.list(keyword, category, year, status, page, size));
    }

    @GetMapping("/stats")
    @RequirePermission("document:archive")
    public Result<Map<String, Object>> stats() {
        return Result.success(archiveService.stats());
    }

    @GetMapping("/{id}")
    @RequirePermission("document:archive")
    public Result<ArchiveVO> detail(@PathVariable Long id) {
        return Result.success(archiveService.detail(id));
    }

    /** 下载原件：先按档案 id 找文件，再走文件服务（台账只存 file_id，不暴露路径）。 */
    @GetMapping("/{id}/download")
    @RequirePermission("document:archive")
    public void download(@PathVariable Long id, HttpServletResponse response) throws IOException {
        DocFile file = archiveService.fileOf(id);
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

    /** 撤销归档：archived → void，必须填备注（留痕）。 */
    @PutMapping("/{id}/void")
    @RequirePermission("document:archive:manage")
    @OperationLog(module = "document", action = "archive-void", needIp = true,
            detail = "撤销归档", businessId = "#p1")
    public Result<Void> voidArchive(@PathVariable Long id,
                                    @RequestBody(required = false) Map<String, String> body) {
        archiveService.voidArchive(id, body == null ? null : body.get("remark"));
        return Result.success();
    }

    /** 到期扫描：90 天内到期且未提醒过的发一条定向通知（幂等）。 */
    @PostMapping("/scan-due")
    @RequirePermission("document:archive:manage")
    @OperationLog(module = "document", action = "archive-scan-due", needIp = false,
            detail = "档案到期扫描")
    public Result<Map<String, Object>> scanDue(@RequestParam(defaultValue = "90") Integer days) {
        return Result.success(archiveService.scanDue(days));
    }

    /** 补登记：扫「近 N 天生成但未归档」的 PDF，把漏登记的文件补进台账；支持 dryRun 预演。 */
    @PostMapping("/rebuild")
    @RequirePermission("document:archive:manage")
    @OperationLog(module = "document", action = "archive-rebuild", needIp = false,
            detail = "档案补登记")
    public Result<Map<String, Object>> rebuild(@RequestBody(required = false) ArchiveRebuildRequest request) {
        ArchiveRebuildRequest req = request == null ? new ArchiveRebuildRequest() : request;
        return Result.success(archiveService.rebuild(req.getSinceDays(), req.getTemplateId(), req.getDryRun()));
    }
}
