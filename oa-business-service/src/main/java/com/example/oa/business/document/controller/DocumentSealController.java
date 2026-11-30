package com.example.oa.business.document.controller;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealPos;
import com.example.oa.business.document.entity.DocSealApply;
import com.example.oa.business.document.entity.DocSigned;
import com.example.oa.business.document.mapper.DocSignedMapper;
import com.example.oa.business.document.service.DocumentAccessGuard;
import com.example.oa.business.document.service.FileStorageService;
import com.example.oa.business.document.service.SealApplyService;
import com.example.oa.business.document.service.SealService;
import com.example.oa.business.document.service.SignService;
import com.example.oa.business.document.service.StampService;
import com.example.oa.business.document.vo.FileVO;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 印章、盖章、签名与验签接口。
 * <p>
 * 纪律：先生成 → 再盖章 → 最后签名。签名接口之后任何对 PDF 的写操作都会让验签失败。
 */
@Slf4j
@RestController
@RequestMapping("/document")
@RequiredArgsConstructor
public class DocumentSealController {

    /**
     * 当前登录人的人名：先按 employeeId 查内部接口，查不到再退回 userId。
     * <p>
     * 签名证书里的 CN 是对外可见的，写 u1 这种账号没有意义；但系统服务不可用时
     * 也不能因此签不了名，所以这里只降级、不抛错。
     */
    private String currentEmployeeName() {
        String employeeId = UserContext.getEmployeeId();
        if (employeeId != null && !employeeId.isBlank()) {
            try {
                Result<EmployeeInternalDTO> resp = employeeFeignClient.getById(employeeId);
                if (resp != null && resp.getData() != null
                        && resp.getData().getRealName() != null
                        && !resp.getData().getRealName().isBlank()) {
                    return resp.getData().getRealName();
                }
            } catch (Exception e) {
                log.warn("查员工姓名失败，签名者退回 userId: {}", e.getMessage());
            }
        }
        return UserContext.getUserId();
    }

    private final SealService sealService;
    private final StampService stampService;
    private final SignService signService;
    private final FileStorageService fileStorageService;
    private final DocumentAccessGuard accessGuard;
    private final SealApplyService sealApplyService;
    private final DocSignedMapper docSignedMapper;
    private final EmployeeFeignClient employeeFeignClient;

    // ---------- 印章 ----------

    @RequirePermission("seal:manage")
    @PostMapping("/seals")
    public Result<Map<String, Object>> createSeal(@RequestParam("file") MultipartFile image,
        @RequestParam String name,
        @RequestParam(required = false) Long deptId,
        @RequestParam(required = false) String shape,
        @RequestParam(required = false) BigDecimal widthMm,
        @RequestParam(required = false) BigDecimal heightMm) throws IOException {
        DocSeal seal = sealService.create(image, name, UserContext.getUserId(), deptId, shape, widthMm, heightMm);
        return Result.success(sealView(seal));
    }

    @GetMapping("/seals")
    public Result<List<Map<String, Object>>> listSeals() {
        return Result.success(sealService.list().stream().map(this::sealView).toList());
    }

    @GetMapping("/seals/{id}/image")
    public void sealImage(@PathVariable Long id, jakarta.servlet.http.HttpServletResponse response) throws IOException {
        DocSeal seal = sealService.require(id);
        byte[] png = sealService.imageOf(seal);
        response.setContentType("image/png");
        response.setContentLength(png.length);
        response.getOutputStream().write(png);
    }

    @RequirePermission("seal:manage")
    @PostMapping("/seals/position")
    public Result<DocSealPos> savePosition(@RequestParam Long templateId,
                                           @RequestParam Long sealId,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam BigDecimal xPct,
                                           @RequestParam BigDecimal yPct,
                                           @RequestParam(required = false) BigDecimal diameterPct,
                                           @RequestParam(required = false) BigDecimal diameterMm,
                                           @RequestParam(required = false) BigDecimal opacity) {
        return Result.success(sealService.savePosition(templateId, sealId, page, xPct, yPct,
                diameterPct, diameterMm, opacity));
    }

    @GetMapping("/seals/position")
    public Result<DocSealPos> getPosition(@RequestParam Long templateId) {
        return Result.success(sealService.positionOf(templateId));
    }

    // ---------- 盖章 ----------

    /**
     * 盖章。
     * <p>
     * 有 `seal:use`（免审）的角色可直接盖；没有该权限的（如销售）必须带 `applyId`，
     * 且申请单必须是 APPROVED、文件与印章一致、未被使用过——这三条在服务端校验，前端无从绕过。
     */
    @RequirePermission("document:use")
    @OperationLog(module = "document", action = "stamp", needIp = true, detail = "盖章 fileId=#p0")
    @PostMapping("/stamp")
    public Result<Map<String, Object>> stamp(@RequestParam Long fileId,
                                             @RequestParam Long sealId,
                                             @RequestParam(required = false) Long applyId,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam BigDecimal xPct,
                                             @RequestParam BigDecimal yPct,
                                             @RequestParam(required = false) BigDecimal diameterPct,
                                             @RequestParam(required = false) BigDecimal diameterMm,
                                             @RequestParam(required = false) BigDecimal opacity) throws IOException {
        List<String> permissions = UserContext.getPermissions();
        boolean direct = permissions != null && permissions.contains("seal:use");

        DocSealApply apply = null;
        if (applyId != null) {
            apply = sealApplyService.validateForStamp(applyId, fileId, sealId);
        } else if (!direct) {
            throw new BusinessException("当前账号无免审用印权限，请先发起用印申请并等待审批");
        }

        DocFile source = fileStorageService.require(fileId);
        accessGuard.check(source);
        byte[] pdf = Files.readAllBytes(fileStorageService.pathOf(source));
        DocSeal seal = sealService.require(sealId);
        // 大小以"放置时的规格"为准（模板设置里选的 42/40/38mm），没给才退回印章自身记录
        BigDecimal wMm = diameterMm != null ? diameterMm : seal.getWidthMm();
        BigDecimal hMm = diameterMm != null ? diameterMm : seal.getHeightMm();
        byte[] stamped = stampService.stamp(pdf, sealService.imageOf(seal), page, xPct, yPct,
                wMm, hMm, diameterPct, opacity);
        DocFile saved = fileStorageService.store(stamped, baseName(source) + "-stamped.pdf", "application/pdf", "stamped");

        String bizNo = null;
        if (apply != null) {
            sealApplyService.markUsed(apply.getId(), saved.getId());
            bizNo = apply.getBizNo();
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("file", fileView(saved));
        body.put("applyBizNo", bizNo);
        return Result.success(body);
    }

    // ---------- 签名与验签 ----------

    @RequirePermission("sign:use")
    @OperationLog(module = "document", action = "sign", needIp = true, detail = "签名 fileId=#p0")
    @PostMapping("/sign")
    public Result<Map<String, Object>> sign(@RequestParam Long fileId,
                                            @RequestParam(required = false) String reason) throws IOException {
        DocFile source = fileStorageService.require(fileId);
        accessGuard.check(source);
        if (!"application/pdf".equalsIgnoreCase(source.getMime())) {
            throw new BusinessException("只能对 PDF 签名，请先转 PDF 或盖章");
        }
        byte[] pdf = Files.readAllBytes(fileStorageService.pathOf(source));
        // 证书里写的是人名，不是登录账号：u1 这种对使用者和验签方都没有意义
        String signerName = currentEmployeeName();
        SignService.SignResult signed = signService.sign(pdf, signerName, reason);

        DocFile saved = fileStorageService.store(signed.pdf(), baseName(source) + "-signed.pdf",
                "application/pdf", "signed");

        DocSigned record = new DocSigned();
        record.setSourceFileId(fileId);
        record.setFilePath(saved.getFilePath());
        record.setFileHash(saved.getSha256());
        record.setCertFingerprint(signed.certFingerprint());
        record.setSignerId(UserContext.getUserId());
        record.setSignedAt(LocalDateTime.now());
        record.setVerifyStatus(DocSigned.VALID);
        record.setCreatedAt(LocalDateTime.now());
        docSignedMapper.insert(record);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("file", fileView(saved));
        body.put("signedId", record.getId());
        body.put("signerName", signerName);
        body.put("signer", signed.signer());
        body.put("signedAt", signed.signedAt());
        body.put("certFingerprint", signed.certFingerprint());
        return Result.success(body);
    }

    @GetMapping("/verify/{signedId}")
    public Result<Map<String, Object>> verify(@PathVariable Long signedId) throws IOException {
        DocSigned record = docSignedMapper.selectById(signedId);
        if (record == null) {
            throw new BusinessException("签名记录不存在: " + signedId);
        }
        byte[] pdf = Files.readAllBytes(fileStorageService.root().resolve(record.getFilePath()).normalize());
        SignService.VerifyResult result = signService.verify(pdf);

        record.setVerifyStatus(result.valid() ? DocSigned.VALID : DocSigned.INVALID);
        docSignedMapper.updateById(record);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("valid", result.valid());
        body.put("signer", result.signer());
        body.put("signedAt", result.signedAt());
        body.put("certFingerprint", result.certFingerprint());
        body.put("message", result.message());
        return Result.success(body);
    }

    private String baseName(DocFile file) {
        String name = file.getFileName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private Map<String, Object> sealView(DocSeal seal) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", seal.getId());
        body.put("name", seal.getName());
        body.put("deptId", seal.getDeptId());
        body.put("imageUrl", "/api/document/seals/" + seal.getId() + "/image");
        return body;
    }

    private FileVO fileView(DocFile file) {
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


