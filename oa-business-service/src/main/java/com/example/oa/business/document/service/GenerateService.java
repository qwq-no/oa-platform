package com.example.oa.business.document.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.dto.GenerateRequest;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSigned;
import com.example.oa.business.document.exception.GenerateException;
import com.example.oa.business.document.mapper.DocSignedMapper;
import com.example.oa.business.document.vo.GenerateResultVO;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 一键生成（B37）：渲染 → PDF → 盖章 → 签名 → 验签，一套事务。
 * <p>
 * 用户不该为"出正式件"点四次按钮；但对内仍是这五步，所以每一步都记在 {@code steps} 里，
 * 失败时能看出停在哪。失败 = 整体失败：本次调用新建的文件与签名记录全部撤销
 * （物理删 + {@code doc_file.deleted=1}，见 {@link FileStorageService#delete(Long)}），
 * 不留"半成品"——半成品比没有更麻烦，用户会拿它当正式件用。
 * <p>
 * 章是模板的附属：{@code schemeId} 留空就是不盖章，绝不退回默认方案。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GenerateService {

    public static final String STEP_RENDER = "RENDER";
    public static final String STEP_PDF = "PDF";
    public static final String STEP_STAMP = "STAMP";
    public static final String STEP_SIGN = "SIGN";
    public static final String STEP_VERIFY = "VERIFY";

    private static final String MIME_PDF = "application/pdf";
    private static final String MIME_DOCX =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private final LayoutService layoutService;
    private final SealSchemeService sealSchemeService;
    private final SignService signService;
    private final FileStorageService fileStorageService;
    private final SignerNameResolver signerNameResolver;
    private final DocSignedMapper docSignedMapper;
    private final ArchiveLifecycleService archiveLifecycleService;

    public GenerateResultVO generate(GenerateRequest request) {
        Long templateId = request.getTemplateId();
        String fmt = normalizeFormat(request.getFormat());
        boolean sign = request.getSign() == null || request.getSign();
        boolean keepDocx = Boolean.TRUE.equals(request.getKeepDocx());

        // 权限先挡：没签名权限就不该走到"渲染完才发现"那一步，也别白花一次 Gotenberg
        if (sign) {
            requireSignPermission();
        }
        if ("docx".equals(fmt) && (request.getSchemeId() != null || sign)) {
            throw new BusinessException("docx 不能盖章或签名，请改用 pdf");
        }

        GenerateResultVO result = new GenerateResultVO();
        List<Long> created = new ArrayList<>();
        DocSigned signedRow = null;
        boolean verifyValid = false;
        String step = STEP_RENDER;
        try {
            // 1) 渲染：值写进 docx（内存里，先不落盘）
            LayoutService.Draft draft = layoutService.draft(templateId, request.getValues());
            result.getSteps().add(GenerateResultVO.Step.ok(STEP_RENDER));

            if ("docx".equals(fmt)) {
                fillFile(result, store(draft.docx(), draft.baseName() + ".docx", MIME_DOCX, "generated", created));
                emitArchive(result.getFileId(), templateId, null, null, null);
                return result;
            }

            // 2) 转 PDF：坐标框绑定在这一步画上去
            step = STEP_PDF;
            byte[] pdf = layoutService.pdfOf(draft);
            result.getSteps().add(GenerateResultVO.Step.ok(STEP_PDF));

            if (keepDocx) {
                DocFile docx = store(draft.docx(), draft.baseName() + ".docx", MIME_DOCX, "generated", created);
                result.setDocxFileId(docx.getId());
            }
            DocFile current = store(pdf, draft.baseName() + ".pdf", MIME_PDF, "generated", created);

            // 3) 盖章（可选）：方案归属在 stampByScheme 里校验，不属于该模板当场失败
            step = STEP_STAMP;
            if (request.getSchemeId() != null) {
                current = sealSchemeService.stampByScheme(current.getId(), request.getSchemeId(), templateId);
                created.add(current.getId());
                result.getSteps().add(GenerateResultVO.Step.ok(STEP_STAMP));
            } else {
                result.getSteps().add(GenerateResultVO.Step.skipped(STEP_STAMP));
            }

            // 4) 签名
            step = STEP_SIGN;
            if (sign) {
                SignService.SignResult signed = signService.sign(readAll(current),
                        signerNameResolver.resolve(), request.getReason());
                DocFile signedFile = store(signed.pdf(), baseName(current) + "-signed.pdf", MIME_PDF, "signed", created);
                signedRow = new DocSigned();
                signedRow.setSourceFileId(current.getId());
                signedRow.setFilePath(signedFile.getFilePath());
                signedRow.setFileHash(signedFile.getSha256());
                signedRow.setCertFingerprint(signed.certFingerprint());
                signedRow.setSignerId(UserContext.getUserId());
                signedRow.setSignedAt(LocalDateTime.now());
                signedRow.setVerifyStatus(DocSigned.VALID);
                signedRow.setCreatedAt(LocalDateTime.now());
                signService.record(signedRow);
                result.getSteps().add(GenerateResultVO.Step.ok(STEP_SIGN));
                current = signedFile;

                // 5) 验签：签完立刻验，别把一个"签坏了"的文件当成果交出去
                step = STEP_VERIFY;
                SignService.VerifyResult verified = signService.verify(readAll(current));
                signService.updateVerifyStatus(signedRow, verified.valid());
                if (!verified.valid()) {
                    throw new BusinessException("验签未通过：" + verified.message());
                }
                result.getSteps().add(GenerateResultVO.Step.ok(STEP_VERIFY));
                result.setVerify(toVerify(verified));
                verifyValid = verified.valid();
            }

            fillFile(result, current);
            emitArchive(result.getFileId(), templateId, verifyValid,
                    signedRow == null ? null : signedRow.getSignerId(),
                    signedRow == null ? null : signedRow.getCertFingerprint());
            return result;
        } catch (Exception e) {
            rollback(created, signedRow);
            String msg = messageOf(e);
            log.warn("一键生成失败（{}）：{}", step, msg);
            result.getSteps().add(GenerateResultVO.Step.failed(step, msg));
            throw new GenerateException(msg, result.getSteps());
        }
    }

    /** 失败回滚：逆序删掉本次新建的文件，签名记录也删（不留半成品） */
    private void rollback(List<Long> created, DocSigned signedRow) {
        if (signedRow != null && signedRow.getId() != null) {
            try {
                docSignedMapper.deleteById(signedRow.getId());
            } catch (Exception e) {
                log.warn("回滚签名记录失败 id={}: {}", signedRow.getId(), e.getMessage());
            }
        }
        for (int i = created.size() - 1; i >= 0; i--) {
            try {
                fileStorageService.delete(created.get(i));
            } catch (Exception e) {
                log.warn("回滚文件失败 fileId={}: {}", created.get(i), e.getMessage());
            }
        }
    }

    /**
     * 生成成功后发归档事件（B63）。事件写失败/归档失败都不回滚生成结果——
     * 文件已经是用户要的成品，归档是可补登记的副产品。
     */
    private void emitArchive(Long fileId, Long templateId, Boolean verifyValid,
                             String signerId, String certFingerprint) {
        try {
            String generatedBy = UserContext.getEmployeeId();
            if (generatedBy == null || generatedBy.isBlank()) {
                generatedBy = UserContext.getUserId();
            }
            archiveLifecycleService.emitGenerated(fileId, templateId, generatedBy,
                    verifyValid, signerId, certFingerprint);
        } catch (Exception e) {
            log.warn("生成事件写入失败（不影响生成结果）: fileId={}, msg={}", fileId, e.getMessage());
        }
    }

    private void requireSignPermission() {
        List<String> permissions = UserContext.getPermissions();
        if (permissions == null || !permissions.contains("sign:use")) {
            throw new PermissionDeniedException("没有数字签名权限");
        }
    }

    private DocFile store(byte[] content, String name, String mime, String category, List<Long> created) {
        try {
            DocFile file = fileStorageService.store(content, name, mime, category);
            created.add(file.getId());
            return file;
        } catch (IOException e) {
            throw new BusinessException("保存文件失败：" + e.getMessage());
        }
    }

    private byte[] readAll(DocFile file) {
        try {
            return Files.readAllBytes(fileStorageService.pathOf(file));
        } catch (IOException e) {
            throw new BusinessException("读取文件失败：" + e.getMessage());
        }
    }

    private void fillFile(GenerateResultVO result, DocFile file) {
        result.setFileId(file.getId());
        result.setFileName(file.getFileName());
        result.setMime(file.getMime());
        result.setDownloadUrl("/api/document/files/" + file.getId() + "/download");
    }

    private GenerateResultVO.Verify toVerify(SignService.VerifyResult verified) {
        GenerateResultVO.Verify verify = new GenerateResultVO.Verify();
        verify.setValid(verified.valid());
        verify.setSigner(verified.signer());
        verify.setCertFingerprint(verified.certFingerprint());
        verify.setSignedAt(verified.signedAt());
        verify.setMessage(verified.message());
        return verify;
    }

    private static String baseName(DocFile file) {
        String name = file.getFileName() == null ? "document" : file.getFileName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String normalizeFormat(String format) {
        if (format == null || format.isBlank()) {
            return "pdf";
        }
        String fmt = format.toLowerCase();
        if (!"pdf".equals(fmt) && !"docx".equals(fmt)) {
            throw new BusinessException("只支持 pdf / docx");
        }
        return fmt;
    }

    private static String messageOf(Exception e) {
        if (e instanceof BusinessException) {
            return ((BusinessException) e).getMsg();
        }
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
