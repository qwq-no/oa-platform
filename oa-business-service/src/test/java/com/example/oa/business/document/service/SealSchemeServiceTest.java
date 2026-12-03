package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 印章方案：同页重叠必须拒绝、不同页/贴边放行、直径口径归一、JSON 契约是 xPct。
 * <p>
 * 几何口径（写死，不许自己发明）：xMm = xPct/100*210，yMm = yPct/100*297，
 * wMm = diameterMm（缺省回退 diameterPct/100*210），hMm = wMm*(图高/图宽)，
 * 相交 = 两个方向的重叠都 > 0.5mm。
 */
class SealSchemeServiceTest {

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

    /** 真实 PNG 字节，宽高比决定 hMm */
    private byte[] png(int w, int h) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 章：200x100 的图 => 高是宽的一半 */
    private DocSeal seal(long id, String name) {
        DocSeal seal = new DocSeal();
        seal.setId(id);
        seal.setName(name);
        when(sealService.require(id)).thenReturn(seal);
        when(sealService.imageOf(seal)).thenReturn(png(200, 100));
        return seal;
    }

    private SealSchemeService.ItemInput item(long sealId, int page, String xPct, String yPct,
                                            String diameterPct, String diameterMm) {
        return new SealSchemeService.ItemInput(sealId, page,
                new BigDecimal(xPct), new BigDecimal(yPct),
                diameterPct == null ? null : new BigDecimal(diameterPct),
                diameterMm == null ? null : new BigDecimal(diameterMm),
                BigDecimal.ONE);
    }

    @Test
    void 同页两个章相交时拒绝_并说明页码和章名() {
        seal(1L, "合同专用章");
        seal(2L, "法人章");

        assertThatThrownBy(() -> service.save(1L, null, "方案A", List.of(
                item(1L, 1, "10", "10", null, "42"),
                item(2L, 1, "20", "10", null, "42"))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("第 1 页")
                .hasMessageContaining("合同专用章")
                .hasMessageContaining("法人章")
                .hasMessageContaining("重叠");

        verify(itemMapper, never()).insert(any(DocSealSchemeItem.class));
        verify(itemMapper, never()).delete(any());
    }

    @Test
    void 同一坐标但不同页时放行() {
        seal(1L, "合同专用章");
        seal(2L, "法人章");

        service.save(1L, null, "方案A", List.of(
                item(1L, 1, "10", "10", null, "42"),
                item(2L, 2, "10", "10", null, "42")));

        verify(itemMapper, times(2)).insert(any(DocSealSchemeItem.class));
    }

    @Test
    void 贴边0点4毫米不算重叠() {
        seal(1L, "合同专用章");
        seal(2L, "法人章");
        // A: 21mm..63mm；B 起点 62.6mm => 水平重叠 0.4mm（<=0.5mm 容差）
        service.save(1L, null, "方案A", List.of(
                item(1L, 1, "10", "10", null, "42"),
                item(2L, 1, "29.8095238095", "10", null, "42")));

        verify(itemMapper, times(2)).insert(any(DocSealSchemeItem.class));
    }

    @Test
    void 只给毫米时直径百分比按页码宽度归一() {
        seal(1L, "合同专用章");

        service.save(1L, null, "方案A", List.of(item(1L, 1, "10", "10", null, "42")));

        DocSealSchemeItem saved = captureInserted().get(0);
        assertThat(saved.getDiameterPct()).isEqualByComparingTo("20.0000");
    }

    @Test
    void 直径两个都没给时按42毫米折算() {
        seal(1L, "合同专用章");

        service.save(1L, null, "方案A", List.of(item(1L, 1, "10", "10", null, null)));

        DocSealSchemeItem saved = captureInserted().get(0);
        assertThat(saved.getDiameterPct()).isEqualByComparingTo("20.0000");
    }

    @Test
    void 序列化用xPct而不是Lombok推断的xpct() throws Exception {
        DocSealSchemeItem item = new DocSealSchemeItem();
        item.setPosX(new BigDecimal("12.5"));
        item.setPosY(new BigDecimal("30"));

        String json = new ObjectMapper().writeValueAsString(item);

        assertThat(json).contains("\"xPct\"").contains("\"yPct\"");
        assertThat(json).doesNotContain("\"xpct\"").doesNotContain("\"ypct\"");
    }

    private List<DocSealSchemeItem> captureInserted() {
        ArgumentCaptor<DocSealSchemeItem> captor = ArgumentCaptor.forClass(DocSealSchemeItem.class);
        verify(itemMapper, Mockito.atLeastOnce()).insert(captor.capture());
        return captor.getAllValues();
    }
}
