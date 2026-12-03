package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 证伪「存量 diameterPct=null 会让盖章退化」这个说法。
 * <p>
 * B03 报告里写过"老方案盖章时 diameterPct 为空会退化"。但 {@code StampService} 在
 * {@code widthMm > 0} 的分支里根本不读 {@code diameterPct}，而 {@code diameterMm}
 * 有值（42）时 widthMm 就是 42——所以这个说法要么被证伪，要么测试会红。
 * 这个测试就是那把尺子：断言真实传给 {@code stamp(...)} 的宽高是 42/42、且不抛异常。
 */
class LegacyDiameterTest {

    @TempDir
    Path tmp;

    private DocSealSchemeMapper schemeMapper;
    private DocSealSchemeItemMapper itemMapper;
    private TemplateService templateService;
    private SealService sealService;
    private StampService stampService;
    private FileStorageService fileStorageService;
    private DocumentAccessGuard accessGuard;
    private SealSchemeService service;

    @BeforeEach
    void setUp() {
        schemeMapper = Mockito.mock(DocSealSchemeMapper.class);
        itemMapper = Mockito.mock(DocSealSchemeItemMapper.class);
        templateService = Mockito.mock(TemplateService.class);
        sealService = Mockito.mock(SealService.class);
        stampService = Mockito.mock(StampService.class);
        fileStorageService = Mockito.mock(FileStorageService.class);
        accessGuard = Mockito.mock(DocumentAccessGuard.class);
        service = new SealSchemeService(schemeMapper, itemMapper, templateService,
                sealService, stampService, fileStorageService, accessGuard);
    }

    @Test
    void 存量条目直径百分比为空时_仍按毫米画出42毫米的章() throws Exception {
        // 存量行：diameterPct 为空，只有 diameterMm=42（普通条目，非骑缝）
        DocSealSchemeItem legacy = new DocSealSchemeItem();
        legacy.setSealId(7L);
        legacy.setPage(1);
        legacy.setPosX(new BigDecimal("10"));
        legacy.setPosY(new BigDecimal("40"));
        legacy.setDiameterPct(null);
        legacy.setDiameterMm(new BigDecimal("42"));
        legacy.setOpacity(BigDecimal.ONE);
        legacy.setRidge(0);

        // 印章自身规格故意留空：证明"能画出来"不依赖 seal.widthMm 兜底
        DocSeal seal = new DocSeal();
        seal.setId(7L);
        seal.setName("存量章");
        when(sealService.require(7L)).thenReturn(seal);
        when(sealService.imageOf(seal)).thenReturn(new byte[]{1, 2, 3});

        DocSealScheme scheme = new DocSealScheme();
        scheme.setId(3L);
        when(schemeMapper.selectById(3L)).thenReturn(scheme);
        when(itemMapper.selectList(any())).thenReturn(List.of(legacy));

        Path pdfFile = tmp.resolve("legacy.pdf");
        Files.write(pdfFile, onePagePdf());
        DocFile source = new DocFile();
        source.setId(5L);
        source.setFilePath("in/legacy.pdf");
        source.setFileName("legacy.pdf");
        when(fileStorageService.require(5L)).thenReturn(source);
        when(fileStorageService.pathOf(source)).thenReturn(pdfFile);
        DocFile saved = new DocFile();
        saved.setId(9L);
        when(fileStorageService.store(any(byte[].class), anyString(), anyString(), anyString()))
                .thenReturn(saved);
        when(stampService.stamp(any(), any(), anyInt(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new byte[]{9});

        service.stampByScheme(5L, 3L);

        ArgumentCaptor<BigDecimal> width = ArgumentCaptor.forClass(BigDecimal.class);
        ArgumentCaptor<BigDecimal> height = ArgumentCaptor.forClass(BigDecimal.class);
        ArgumentCaptor<BigDecimal> pct = ArgumentCaptor.forClass(BigDecimal.class);
        verify(stampService, times(1)).stamp(any(), any(), Mockito.eq(1), any(), any(),
                width.capture(), height.capture(), pct.capture(), any());

        assertThat(width.getValue()).isEqualByComparingTo("42");
        assertThat(height.getValue()).isEqualByComparingTo("42");
        assertThat(pct.getValue()).as("diameterPct 原样透传，不参与 mm 分支").isNull();
    }

    private byte[] onePagePdf() {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
