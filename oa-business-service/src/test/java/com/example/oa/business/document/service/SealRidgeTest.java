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
 * 骑缝章三态：NONE 普通章 / RIGHT 跨 page 右缘与 page+1 左缘 / LEFT 跨 page 左缘与 page-1 右缘。
 * <p>
 * 几何口径（写死）：半宽 = d/2，两半同 y、同宽、不留缝；x_pct 不参与骑缝定位。
 * 只有旧 ridge=1 的数据按 RIGHT 解释（双写兼容）。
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

    /** 新契约：ridgeSide 直接给 NONE/RIGHT/LEFT */
    private SealSchemeService.ItemInput item(long sealId, int page, String xPct, String yPct,
                                             String diameterMm, String ridgeSide) {
        return new SealSchemeService.ItemInput(sealId, page,
                new BigDecimal(xPct), new BigDecimal(yPct), null,
                diameterMm == null ? null : new BigDecimal(diameterMm), BigDecimal.ONE, null, ridgeSide);
    }

    /** 旧契约：只有 ridge 布尔（B04 及更早的调用方） */
    private SealSchemeService.ItemInput legacyItem(long sealId, int page, String xPct, String yPct,
                                                   String diameterMm, Boolean ridge) {
        return new SealSchemeService.ItemInput(sealId, page,
                new BigDecimal(xPct), new BigDecimal(yPct), null,
                diameterMm == null ? null : new BigDecimal(diameterMm), BigDecimal.ONE, ridge);
    }

    private DocSealSchemeItem storedItem(long sealId, int page, String xPct, String yPct,
                                         String diameterMm, String ridgeSide) {
        DocSealSchemeItem item = new DocSealSchemeItem();
        item.setSealId(sealId);
        item.setPage(page);
        item.setPosX(new BigDecimal(xPct));
        item.setPosY(new BigDecimal(yPct));
        item.setDiameterMm(new BigDecimal(diameterMm));
        item.setDiameterPct(new BigDecimal("20.000"));
        item.setOpacity(BigDecimal.ONE);
        item.setRidgeSide(ridgeSide);
        item.setRidge("NONE".equals(ridgeSide) ? 0 : 1);
        return item;
    }

    /** 迁移前的存量行：只有 ridge=1，ridge_side 为空 */
    private DocSealSchemeItem legacyStoredItem(long sealId, int page, String yPct, String diameterMm) {
        DocSealSchemeItem item = storedItem(sealId, page, "0", yPct, diameterMm, null);
        item.setRidge(1);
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

    /** 用真 StampService 画，再把两页渲染出来断言颜色；返回渲染结果 */
    private BufferedImage[] renderStamped(byte[] stamped, int pages) throws Exception {
        BufferedImage[] out = new BufferedImage[pages];
        try (PDDocument doc = Loader.loadPDF(stamped)) {
            PDFRenderer renderer = new PDFRenderer(doc);
            for (int i = 0; i < pages; i++) {
                out[i] = renderer.renderImageWithDPI(i, 96);
            }
        }
        return out;
    }

    private byte[] capturedStampedPdf() throws Exception {
        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(fileStorageService).store(captor.capture(), anyString(), anyString(), anyString());
        return captor.getValue();
    }

    @Test
    void ridgeSide存取往返_旧ridge布尔兼容成RIGHT() {
        seal(1L, "合同专用章");

        service.save(1L, null, "左骑缝方案", List.of(item(1L, 2, "0", "40", "42", "LEFT")));
        service.save(1L, null, "右骑缝方案", List.of(item(1L, 1, "0", "40", "42", "RIGHT")));
        service.save(1L, null, "普通方案", List.of(item(1L, 1, "10", "40", "42", "NONE")));
        // 旧调用方只传 ridge=true → 服务端按 RIGHT 落库，同时双写 ridge=1
        service.save(1L, null, "旧契约方案", List.of(legacyItem(1L, 1, "0", "40", "42", true)));

        List<DocSealSchemeItem> saved = capturedInsert();
        assertThat(saved.get(0).getRidgeSide()).isEqualTo("LEFT");
        assertThat(saved.get(0).getRidge()).isEqualTo(1);
        assertThat(saved.get(1).getRidgeSide()).isEqualTo("RIGHT");
        assertThat(saved.get(1).getRidge()).isEqualTo(1);
        assertThat(saved.get(2).getRidgeSide()).isEqualTo("NONE");
        assertThat(saved.get(2).getRidge()).isEqualTo(0);
        assertThat(saved.get(3).getRidgeSide()).isEqualTo("RIGHT");
        assertThat(saved.get(3).getRidge()).isEqualTo(1);
    }

    @Test
    void 右骑缝页码小于1时拒绝() {
        seal(1L, "合同专用章");

        assertThatThrownBy(() -> service.save(1L, null, "骑缝方案",
                List.of(item(1L, 0, "0", "40", "42", "RIGHT"))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("骑缝章");
    }

    @Test
    void 第1页左骑缝被拒绝() {
        seal(1L, "合同专用章");

        assertThatThrownBy(() -> service.save(1L, null, "左骑缝方案",
                List.of(item(1L, 1, "0", "40", "42", "LEFT"))))
                .isInstanceOf(BusinessException.class)
                .hasMessage("左骑缝需要第 0 页，当前是第 1 页");
        verify(itemMapper, never()).insert(any(DocSealSchemeItem.class));
    }

    @Test
    void ridgeSide非法值被拒绝() {
        seal(1L, "合同专用章");

        assertThatThrownBy(() -> service.save(1L, null, "非法方案",
                List.of(item(1L, 1, "0", "40", "42", "DIAGONAL"))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("ridgeSide 只能是 NONE/RIGHT/LEFT");
    }

    @Test
    void 文档页数不够时拒绝并说清要哪两页() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(1));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 1, "0", "40", "42", "RIGHT")));

        assertThatThrownBy(() -> service.stampByScheme(5L, 3L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("骑缝章需要第 1 页和第 2 页，文档只有 1 页");
    }

    @Test
    void 左骑缝文档页数不够时拒绝() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(1));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 2, "0", "40", "42", "LEFT")));

        assertThatThrownBy(() -> service.stampByScheme(5L, 3L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("左骑缝需要第 1 页和第 2 页，文档只有 1 页");
    }

    @Test
    void 重叠校验把右骑缝当右缘半块算() {
        seal(1L, "合同专用章");   // 骑缝，d=42 => 半宽 21mm，可见区 [189,210]
        seal(2L, "法人章");       // 普通章 x=80% => [168,210]，与可见半块相交
        when(itemMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.save(1L, null, "方案A", List.of(
                item(1L, 1, "0", "40", "42", "RIGHT"),
                item(2L, 1, "80", "40", "42", "NONE"))))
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
                item(1L, 1, "0", "40", "42", "RIGHT"),
                item(2L, 1, "0", "40", "42", "NONE")));

        verify(itemMapper, times(2)).insert(any(DocSealSchemeItem.class));
    }

    @Test
    void 左骑缝的重叠校验按本页左缘半块算() {
        seal(1L, "合同专用章");   // LEFT 落在 page-1 右缘 [189,210] 与 page 左缘 [0,21]
        seal(2L, "法人章");       // 普通章第 2 页 x=0 => [0,42]，与第 2 页左缘半块相交
        when(itemMapper.selectList(any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.save(1L, null, "方案B", List.of(
                item(1L, 2, "0", "40", "42", "LEFT"),
                item(2L, 2, "0", "40", "42", "NONE"))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重叠");
    }

    @Test
    void 普通条目仍然只画一次_走stamp不走裁剪() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(2));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 1, "10", "40", "42", "NONE")));

        service.stampByScheme(5L, 3L);

        verify(stampService, times(1)).stamp(any(), any(), Mockito.eq(1), any(), any(), any(), any(), any(), any());
        verify(stampService, never()).stampClipped(any(), any(), Mockito.anyInt(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void 右骑缝渲染两半贴边并写出证据图() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(2));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 1, "0", "40", "42", "RIGHT")));

        SealSchemeService real = new SealSchemeService(schemeMapper, itemMapper, templateService,
                sealService, new StampService(), fileStorageService, accessGuard);
        real.stampByScheme(5L, 3L);

        BufferedImage[] pages = renderStamped(capturedStampedPdf(), 2);
        BufferedImage p1 = pages[0];
        BufferedImage p2 = pages[1];

        Path evidence = Paths.get("..", "docs", "evidence", "B12");
        Files.createDirectories(evidence);
        ImageIO.write(p1, "png", evidence.resolve("right-ridge-page1.png").toFile());
        ImageIO.write(p2, "png", evidence.resolve("right-ridge-page2.png").toFile());

        int y = (int) (p1.getHeight() * 0.45);
        assertThat(isRed(p1.getRGB(p1.getWidth() - 6, y))).as("第1页右缘应是左半(红)").isTrue();
        assertThat(isRed(p1.getRGB(6, y))).as("第1页左缘不该有章").isFalse();
        assertThat(isBlue(p2.getRGB(6, y))).as("第2页左缘应是右半(蓝)").isTrue();
        assertThat(isRed(p2.getRGB(6, y))).as("第2页左缘不该是红半").isFalse();
    }

    @Test
    void 左骑缝渲染跨上一页右缘与本页左缘并写出证据图() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(2));
        when(itemMapper.selectList(any())).thenReturn(List.of(storedItem(1L, 2, "0", "40", "42", "LEFT")));

        SealSchemeService real = new SealSchemeService(schemeMapper, itemMapper, templateService,
                sealService, new StampService(), fileStorageService, accessGuard);
        real.stampByScheme(5L, 3L);

        BufferedImage[] pages = renderStamped(capturedStampedPdf(), 2);
        BufferedImage p1 = pages[0];
        BufferedImage p2 = pages[1];

        Path evidence = Paths.get("..", "docs", "evidence", "B12");
        Files.createDirectories(evidence);
        ImageIO.write(p1, "png", evidence.resolve("left-ridge-page1.png").toFile());
        ImageIO.write(p2, "png", evidence.resolve("left-ridge-page2.png").toFile());

        int y = (int) (p1.getHeight() * 0.45);
        // LEFT：第 page-1 页（这里第 1 页）右缘露图片左半（红），第 page 页（第 2 页）左缘露右半（蓝）
        assertThat(isRed(p1.getRGB(p1.getWidth() - 6, y))).as("第1页右缘应是左半(红)").isTrue();
        assertThat(isRed(p1.getRGB(6, y))).as("第1页左缘不该有章").isFalse();
        assertThat(isBlue(p2.getRGB(6, y))).as("第2页左缘应是右半(蓝)").isTrue();
        assertThat(isBlue(p2.getRGB(p2.getWidth() - 6, y))).as("第2页右缘不该有章").isFalse();
    }

    @Test
    void 迁移前只有ridge1的存量行仍按右骑缝画() throws Exception {
        seal(1L, "合同专用章");
        givenFile(pdf(2));
        when(itemMapper.selectList(any())).thenReturn(List.of(legacyStoredItem(1L, 1, "40", "42")));

        SealSchemeService real = new SealSchemeService(schemeMapper, itemMapper, templateService,
                sealService, new StampService(), fileStorageService, accessGuard);
        real.stampByScheme(5L, 3L);

        BufferedImage[] pages = renderStamped(capturedStampedPdf(), 2);
        int y = (int) (pages[0].getHeight() * 0.45);
        assertThat(isRed(pages[0].getRGB(pages[0].getWidth() - 6, y)))
                .as("存量 ridge=1 应等同 RIGHT：第1页右缘左半(红)").isTrue();
        assertThat(isBlue(pages[1].getRGB(6, y)))
                .as("存量 ridge=1 应等同 RIGHT：第2页左缘右半(蓝)").isTrue();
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
