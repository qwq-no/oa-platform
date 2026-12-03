package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
import com.example.oa.common.exception.BusinessException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 骑缝章：一枚章跨 page 与 page+1，各露一半。
 * <p>
 * 几何口径（写死）：半宽 = d/2，第 page 页贴右缘显示左半，第 page+1 页贴左缘显示右半，
 * 两半同 y、同宽、不留缝；x_pct 不参与骑缝定位。
 */
class SealRidgeTest {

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
        when(templateService.require(1L)).thenReturn(new DocTemplate());
    }

    /** 200x100 的双色章：左半红、右半蓝 —— 一眼能看出露的是哪一半 */
    private byte[] redPng() {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            BufferedImage img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.RED);
            g.fillRect(0, 0, 100, 100);
            g.setColor(Color.BLUE);
            g.fillRect(100, 0, 100, 100);
            g.dispose();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private DocSeal seal(long id, String name) {
        DocSeal seal = new DocSeal();
        seal.setId(id);
        seal.setName(name);
        when(sealService.require(id)).thenReturn(seal);
        when(sealService.imageOf(seal)).thenReturn(redPng());
        return seal;
    }

    private SealSchemeService.ItemInput item(long sealId, int page, String xPct, String yPct,
                                             String diameterMm, Boolean ridge) {
        return new SealSchemeService.ItemInput(sealId, page,
                new BigDecimal(xPct), new BigDecimal(yPct), null,
                diameterMm == null ? null : new BigDecimal(diameterMm), BigDecimal.ONE, ridge);
    }

    private DocSealSchemeItem storedItem(long sealId, int page, String xPct, String yPct,
                                         String diameterMm, int ridge) {
        DocSealSchemeItem item = new DocSealSchemeItem();
        item.setSealId(sealId);
        item.setPage(page);
        item.setPosX(new BigDecimal(xPct));
        item.setPosY(new BigDecimal(yPct));
        item.setDiameterMm(new BigDecimal(diameterMm));
        item.setDiameterPct(new BigDecimal("20.000"));
        item.setOpacity(BigDecimal.ONE);
        item.setRidge(ridge);
        return item;
    }

    private byte[] pdf(int pages) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage(PDRectangle.A4));
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private void givenFile(byte[] pdfBytes) throws Exception {
        Path file = tmp.resolve("input.pdf");
        Files.write(file, pdfBytes);
        DocFile source = new DocFile();
        source.setId(5L);
        source.setFilePath("in/input.pdf");
        source.setFileName("input.pdf");
        when(fileStorageService.require(5L)).thenReturn(source);
        when(fileStorageService.pathOf(source)).thenReturn(file);
        DocFile saved = new DocFile();
        saved.setId(9L);
        saved.setFileName("input-stamped.pdf");
        when(fileStorageService.store(any(byte[].class), anyString(), anyString(), anyString()))
                .thenReturn(saved);
        DocSealScheme scheme = new DocSealScheme();
        scheme.setId(3L);
        when(schemeMapper.selectById(3L)).thenReturn(scheme);
    }

    @Test
    void ridge标记存取往返_默认是0() {
        seal(1L, "合同专用章");

        service.save(1L, null, "骑缝方案", List.of(item(1L, 1, "0", "40", "42", true)));
        assertThat(capturedInsert().get(0).getRidge()).isEqualTo(1);

        service.save(1L, null, "普通方案", List.of(item(1L, 1, "10", "40", "42", null)));
        assertThat(capturedInsert().get(1).getRidge()).isEqualTo(0);
    }

    @Test
    void 骑缝页码小于1时拒绝() {
        seal(1L, "合同专用章");

        assertThatThrownBy(() -> service.save(1L, null, "骑缝方案",
                List.of(item(1L, 0, "0", "40", "42", true))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("骑缝章");
    }

    @Test
    void 文档页数不够时拒绝并说清要哪两页() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(1));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 1, "0", "40", "42", 1)));

        assertThatThrownBy(() -> service.stampByScheme(5L, 3L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("骑缝章需要第 1 页和第 2 页，文档只有 1 页");
    }

    @Test
    void 重叠校验把骑缝当右缘半块算() {
        seal(1L, "合同专用章");   // 骑缝，d=42 => 半宽 21mm，可见区 [189,210]
        seal(2L, "法人章");       // 普通章 x=80% => [168,210]，与可见半块相交
        when(itemMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.save(1L, null, "方案A", List.of(
                item(1L, 1, "0", "40", "42", true),
                item(2L, 1, "80", "40", "42", null))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重叠");

        verify(itemMapper, never()).insert(any(DocSealSchemeItem.class));
    }

    @Test
    void 页外那半不参与重叠() {
        seal(1L, "合同专用章");   // 骑缝可见区 [189,210]
        seal(2L, "法人章");       // 普通章 x=0 => [0,42]，与可见半块不相交
        when(itemMapper.selectList(any())).thenReturn(List.of());

        service.save(1L, null, "方案A", List.of(
                item(1L, 1, "0", "40", "42", true),
                item(2L, 1, "0", "40", "42", null)));

        verify(itemMapper, times(2)).insert(any(DocSealSchemeItem.class));
    }

    @Test
    void 普通条目仍然只画一次_走stamp不走裁剪() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(2));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 1, "10", "40", "42", 0)));

        service.stampByScheme(5L, 3L);

        verify(stampService, times(1)).stamp(any(), any(), Mockito.eq(1), any(), any(), any(), any(), any(), any());
        verify(stampService, never()).stampClipped(any(), any(), Mockito.anyInt(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void 骑缝渲染两半贴边并写出证据图() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(2));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 1, "0", "40", "42", 1)));

        // 这里要真的画，不能用 mock 的 StampService
        SealSchemeService real = new SealSchemeService(schemeMapper, itemMapper, templateService,
                sealService, new StampService(), fileStorageService, accessGuard);
        real.stampByScheme(5L, 3L);

        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(fileStorageService).store(captor.capture(), anyString(), anyString(), anyString());
        byte[] stamped = captor.getValue();

        Path evidence = Paths.get("..", "docs", "evidence", "B04");
        Files.createDirectories(evidence);
        try (PDDocument doc = Loader.loadPDF(stamped)) {
            PDFRenderer renderer = new PDFRenderer(doc);
            BufferedImage p1 = renderer.renderImageWithDPI(0, 96);
            BufferedImage p2 = renderer.renderImageWithDPI(1, 96);
            ImageIO.write(p1, "png", evidence.resolve("ridge-page1.png").toFile());
            ImageIO.write(p2, "png", evidence.resolve("ridge-page2.png").toFile());

            int y = (int) (p1.getHeight() * 0.45);
            // 第 1 页右缘露的是图片左半（红），左缘是白的
            assertThat(isRed(p1.getRGB(p1.getWidth() - 6, y))).as("第1页右缘应是左半(红)").isTrue();
            assertThat(isRed(p1.getRGB(6, y))).as("第1页左缘不该有章").isFalse();
            // 第 2 页左缘露的是图片右半（蓝）
            assertThat(isBlue(p2.getRGB(6, y))).as("第2页左缘应是右半(蓝)").isTrue();
            assertThat(isRed(p2.getRGB(6, y))).as("第2页左缘不该是红半").isFalse();
        }
    }

    private boolean isRed(int rgb) {
        Color c = new Color(rgb, true);
        return c.getRed() > 180 && c.getGreen() < 90 && c.getBlue() < 90;
    }

    private boolean isBlue(int rgb) {
        Color c = new Color(rgb, true);
        return c.getBlue() > 180 && c.getRed() < 90 && c.getGreen() < 90;
    }

    private List<DocSealSchemeItem> capturedInsert() {
        ArgumentCaptor<DocSealSchemeItem> captor = ArgumentCaptor.forClass(DocSealSchemeItem.class);
        verify(itemMapper, Mockito.atLeastOnce()).insert(captor.capture());
        return captor.getAllValues();
    }
}
