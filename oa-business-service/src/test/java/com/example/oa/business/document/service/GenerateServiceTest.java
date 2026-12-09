package com.example.oa.business.document.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.dto.GenerateRequest;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSigned;
import com.example.oa.business.document.exception.GenerateException;
import com.example.oa.business.document.mapper.DocSignedMapper;
import com.example.oa.business.document.vo.GenerateResultVO;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 一键生成的编排语义（B37）：步骤序列、可选步骤、失败整体回滚。
 * <p>
 * 渲染与转换本身在 {@code LayoutService}/{@code PdfConvertService} 里，另有真实接口验收；
 * 这里只盯"哪几步出现、失败了删不删、删的顺序对不对"。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GenerateServiceTest {

    @Mock
    private LayoutService layoutService;
    @Mock
    private SealSchemeService sealSchemeService;
    @Mock
    private SignService signService;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private SignerNameResolver signerNameResolver;
    @Mock
    private DocSignedMapper docSignedMapper;
    @Mock
    private ArchiveLifecycleService archiveLifecycleService;

    @TempDir
    Path tempDir;

    private GenerateService service;
    private final AtomicLong ids = new AtomicLong(100);
    private final List<String> writtenNames = new ArrayList<>();

    private static final byte[] DOCX = "docx-bytes".getBytes();
    private static final byte[] PDF = "pdf-bytes".getBytes();

    @BeforeEach
    void setUp() throws Exception {
        service = new GenerateService(layoutService, sealSchemeService, signService,
                fileStorageService, signerNameResolver, docSignedMapper, archiveLifecycleService);
        UserContext.set("u1", "EMP0001", List.of("document:use", "sign:use"));

        when(layoutService.draft(anyLong(), any()))
                .thenReturn(new LayoutService.Draft("开题报告-1207", DOCX, List.of(), Map.of("a", "b")));
        when(layoutService.pdfOf(any())).thenReturn(PDF);
        when(fileStorageService.store(any(), anyString(), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String name = inv.getArgument(1);
                    writtenNames.add(name);
                    return file(name);
                });
        // 签名/验签都会把文件读回来：给一个真实存在的临时文件，而不是让 pathOf 返回 null
        Path onDisk = tempDir.resolve("doc.pdf");
        Files.write(onDisk, PDF);
        when(fileStorageService.pathOf(any())).thenReturn(onDisk);
        when(signerNameResolver.resolve()).thenReturn("张三");
        when(signService.record(any())).thenAnswer(inv -> {
            DocSigned row = inv.getArgument(0);
            row.setId(900L);
            return row;
        });
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void 不盖章不签名时只走渲染与PDF() throws Exception {
        GenerateRequest request = request(false, null);

        GenerateResultVO result = service.generate(request);

        assertThat(steps(result)).containsExactly("RENDER:ok", "PDF:ok", "STAMP:skipped");
        assertThat(result.getVerify()).isNull();
        assertThat(result.getFileId()).isNotNull();
        assertThat(result.getFileName()).endsWith(".pdf");
        verify(sealSchemeService, never()).stampByScheme(anyLong(), any(), anyLong());
        verify(signService, never()).sign(any(), any(), any());
    }

    @Test
    void 盖章且签名时五步齐全且验签通过() throws Exception {
        when(sealSchemeService.stampByScheme(anyLong(), anyLong(), anyLong()))
                .thenAnswer(inv -> file("开题报告-1207-stamped.pdf"));
        when(signService.sign(any(), anyString(), any())).thenReturn(
                new SignService.SignResult(PDF, "张三", new Date(), "FP:1234"));
        when(signService.verify(any())).thenReturn(
                new SignService.VerifyResult(true, "CN=张三", new Date(), "FP:1234", "签名有效"));

        GenerateResultVO result = service.generate(request(true, 12L));

        assertThat(steps(result)).containsExactly(
                "RENDER:ok", "PDF:ok", "STAMP:ok", "SIGN:ok", "VERIFY:ok");
        assertThat(result.getVerify().isValid()).isTrue();
        assertThat(result.getVerify().getSigner()).isEqualTo("CN=张三");
        assertThat(result.getFileName()).endsWith("-signed.pdf");
        verify(signService).updateVerifyStatus(any(), eq(true));
    }

    @Test
    void 签名关闭时SIGN与VERIFY两步都不出现() {
        GenerateResultVO result = service.generate(request(false, null));

        assertThat(steps(result)).noneMatch(s -> s.startsWith("SIGN") || s.startsWith("VERIFY"));
    }

    @Test
    void 方案不属于模板时整体失败且零残留() throws Exception {
        when(sealSchemeService.stampByScheme(anyLong(), anyLong(), anyLong()))
                .thenThrow(new BusinessException("方案不属于该模板"));

        assertThatThrownBy(() -> service.generate(request(false, 99L)))
                .isInstanceOf(GenerateException.class)
                .satisfies(e -> {
                    GenerateException ex = (GenerateException) e;
                    assertThat(ex.getMsg()).isEqualTo("方案不属于该模板");
                    assertThat(ex.getSteps().get(ex.getSteps().size() - 1).getName()).isEqualTo("STAMP");
                    assertThat(ex.getSteps().get(ex.getSteps().size() - 1).isOk()).isFalse();
                    assertThat(ex.getSteps().get(ex.getSteps().size() - 1).getMsg()).isEqualTo("方案不属于该模板");
                });

        // 渲染产物 PDF 是本次新建的第一个文件：必须被撤销，且只撤销它
        assertThat(writtenNames).hasSize(1);
        verify(fileStorageService, times(1)).delete(anyLong());
    }

    @Test
    void 签名失败时前面的PDF被删且不留签名记录() throws Exception {
        when(signService.sign(any(), anyString(), any())).thenThrow(new BusinessException("签名失败"));

        assertThatThrownBy(() -> service.generate(request(true, null)))
                .isInstanceOf(GenerateException.class);

        verify(fileStorageService, times(1)).delete(anyLong());
        verify(signService, never()).record(any());
        verify(docSignedMapper, never()).deleteById(anyLong());
    }

    @Test
    void 验签不通过时也回滚且不返回成果() throws Exception {
        when(signService.sign(any(), anyString(), any())).thenReturn(
                new SignService.SignResult(PDF, "张三", new Date(), "FP:1234"));
        when(signService.verify(any())).thenReturn(
                new SignService.VerifyResult(false, "CN=张三", new Date(), "FP:1234", "摘要不一致"));

        assertThatThrownBy(() -> service.generate(request(true, null)))
                .isInstanceOf(GenerateException.class)
                .hasMessageContaining("验签未通过");

        // PDF + 签名产物两份都要删；签名记录也要删
        verify(fileStorageService, times(2)).delete(anyLong());
        verify(docSignedMapper).deleteById(anyLong());
    }

    @Test
    void 没有签名权限时不渲染也不落盘() throws Exception {
        UserContext.set("u1", "EMP0001", List.of("document:use"));

        assertThatThrownBy(() -> service.generate(request(true, null)))
                .isInstanceOf(com.example.oa.common.exception.PermissionDeniedException.class);

        verify(layoutService, never()).draft(anyLong(), any());
        assertThat(writtenNames).isEmpty();
    }

    private GenerateRequest request(boolean sign, Long schemeId) {
        GenerateRequest request = new GenerateRequest();
        request.setTemplateId(18L);
        request.setValues(Map.of("studentname", "张三"));
        request.setSchemeId(schemeId);
        request.setSign(sign);
        return request;
    }

    private DocFile file(String name) {
        DocFile file = new DocFile();
        file.setId(ids.incrementAndGet());
        file.setFileName(name);
        file.setMime(name.endsWith(".docx") ? "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                : "application/pdf");
        file.setSha256("sha-" + file.getId());
        file.setFilePath("generated/" + name);
        return file;
    }

    private List<String> steps(GenerateResultVO result) {
        return result.getSteps().stream()
                .map(s -> s.getName() + (s.isSkipped() ? ":skipped" : s.isOk() ? ":ok" : ":fail"))
                .toList();
    }
}
