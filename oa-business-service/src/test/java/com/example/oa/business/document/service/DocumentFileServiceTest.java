package com.example.oa.business.document.service;

import com.example.oa.business.document.mapper.DocArchiveMapper;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocSignedMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 单文件删除的引用守卫（B86）。
 * <p>
 * 四类引用各一条拒绝用例，文案必须能让用户知道下一步怎么做；再一条无引用成功用例，
 * 证明守卫全过之后确实调到底层物理删除。另外两条边界：null id 与「被两条引用同时命中」
 * 都要走幂等/先命中的那条，不做多余的写操作。
 */
class DocumentFileServiceTest {

    private FileStorageService fileStorageService;
    private DocTemplateMapper templateMapper;
    private DocExtractTaskMapper taskMapper;
    private DocArchiveMapper archiveMapper;
    private DocSignedMapper signedMapper;
    private DocumentFileService service;

    @BeforeEach
    void setUp() {
        fileStorageService = Mockito.mock(FileStorageService.class);
        templateMapper = Mockito.mock(DocTemplateMapper.class);
        taskMapper = Mockito.mock(DocExtractTaskMapper.class);
        archiveMapper = Mockito.mock(DocArchiveMapper.class);
        signedMapper = Mockito.mock(DocSignedMapper.class);
        // 默认全部无引用：每条用例只给自己关心的那条打桩，顺带证明其余守卫是 0 也能继续往下走
        when(templateMapper.selectCount(any())).thenReturn(0L);
        when(taskMapper.selectCount(any())).thenReturn(0L);
        when(archiveMapper.selectCount(any())).thenReturn(0L);
        when(signedMapper.selectCount(any())).thenReturn(0L);
        service = new DocumentFileService(fileStorageService, templateMapper, taskMapper, archiveMapper, signedMapper);
    }

    @Test
    void 是模板底稿时拒绝并提示先删模板() {
        when(templateMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.delete(151L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该文件是模板底稿，请先在文档设置里删除模板");

        // 命中第一个守卫就该停，后面的查询都不该发
        verifyNoInteractions(taskMapper, archiveMapper, signedMapper);
        verify(fileStorageService, never()).delete(anyLong());
    }

    @Test
    void 有抽取任务时拒绝并说明会打断校对台() {
        when(taskMapper.selectCount(any())).thenReturn(2L);

        assertThatThrownBy(() -> service.delete(152L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该文件有抽取任务，删了会打断校对台");

        verifyNoInteractions(archiveMapper, signedMapper);
        verify(fileStorageService, never()).delete(anyLong());
    }

    @Test
    void 已归档时拒绝() {
        when(archiveMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.delete(153L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该文件已归档，不能删除");

        verify(fileStorageService, never()).delete(anyLong());
    }

    @Test
    void 有签章记录时拒绝() {
        when(signedMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.delete(154L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该文件有签章记录，不能删除");

        verify(fileStorageService, never()).delete(anyLong());
    }

    @Test
    void 无引用时物理删除() {
        assertThatCode(() -> service.delete(155L)).doesNotThrowAnyException();

        verify(fileStorageService).delete(155L);
    }

    @Test
    void 文件id为空按幂等成功且不查引用() {
        assertThatCode(() -> service.delete(null)).doesNotThrowAnyException();

        verifyNoInteractions(fileStorageService, templateMapper, taskMapper, archiveMapper, signedMapper);
    }

    @Test
    void 被两类引用同时命中时按模板底稿先拒() {
        when(templateMapper.selectCount(any())).thenReturn(1L);
        when(archiveMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.delete(156L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("模板底稿");

        verifyNoInteractions(archiveMapper);
        verify(fileStorageService, never()).delete(anyLong());
    }
}
