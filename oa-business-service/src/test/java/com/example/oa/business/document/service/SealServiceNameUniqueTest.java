package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.mapper.DocSealMapper;
import com.example.oa.business.document.mapper.DocSealPosMapper;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 印章名称唯一：同名不得再建，且必须在落盘之前拒绝（否则留下孤儿文件）。
 */
class SealServiceNameUniqueTest {

    private DocSealMapper sealMapper;
    private FileStorageService fileStorageService;
    private SealService service;
    private MultipartFile png;

    @BeforeEach
    void setUp() {
        sealMapper = Mockito.mock(DocSealMapper.class);
        fileStorageService = Mockito.mock(FileStorageService.class);
        service = new SealService(sealMapper, Mockito.mock(DocSealPosMapper.class), fileStorageService);
        png = Mockito.mock(MultipartFile.class);
        when(png.getOriginalFilename()).thenReturn("seal.png");
    }

    @Test
    void 同名印章拒绝创建且不落盘() throws Exception {
        when(sealMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(png, "合同专用章", "u1", 1L, "CIRCLE",
                BigDecimal.valueOf(42), BigDecimal.valueOf(42)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("印章名称已存在: 合同专用章");

        verify(fileStorageService, never()).store(any(), anyString(), anyString());
    }

    @Test
    void 空白名称拒绝创建且不落盘() throws Exception {
        when(sealMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.create(png, "   ", "u1", 1L, "CIRCLE",
                BigDecimal.valueOf(42), BigDecimal.valueOf(42)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("印章名称不能为空");

        verify(fileStorageService, never()).store(any(), anyString(), anyString());
    }

    @Test
    void 名称前后空白被裁掉后建档() throws Exception {
        when(sealMapper.selectCount(any())).thenReturn(0L);
        DocFile stored = new DocFile();
        stored.setId(7L);
        stored.setFilePath("seals/20261203/abc.png");
        when(fileStorageService.store(any(), eq("seals"), eq("u1"))).thenReturn(stored);

        DocSeal seal = service.create(png, "  合同专用章  ", "u1", 1L, "CIRCLE",
                BigDecimal.valueOf(42), BigDecimal.valueOf(42));

        assertThat(seal.getName()).isEqualTo("合同专用章");
        assertThat(seal.getImagePath()).isEqualTo("seals/20261203/abc.png");
        assertThat(seal.getActive()).isEqualTo(1);
        verify(sealMapper).insert(any(DocSeal.class));
    }

    @Test
    void 非PNG在查重之前就被拒绝() throws Exception {
        when(sealMapper.selectCount(any())).thenReturn(1L);
        when(png.getOriginalFilename()).thenReturn("seal.jpg");

        assertThatThrownBy(() -> service.create(png, "合同专用章", "u1", 1L, "CIRCLE",
                BigDecimal.valueOf(42), BigDecimal.valueOf(42)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("PNG");

        verify(sealMapper, never()).selectCount(any());
    }
}
