package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocExtractResult;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocExtractResultMapper;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 模板删除：物理删 + 级联清子树（方案条目 → 方案 → 布局 → 抽取结果 → 抽取任务 → 模板）。
 * <p>
 * 子表都按「先查 id、再按 id 批量删」实现，所以这里能断言删的<b>正好是哪些 id</b>：
 * 交叉验证用第二个模板的 id 证明不会误删别人的数据。
 */
class TemplateDeleteTest {

    private DocTemplateMapper templateMapper;
    private DocSealSchemeMapper schemeMapper;
    private DocSealSchemeItemMapper schemeItemMapper;
    private DocLayoutFieldMapper layoutFieldMapper;
    private DocExtractTaskMapper taskMapper;
    private DocExtractResultMapper resultMapper;
    private FileStorageService fileStorageService;
    private TemplateService service;

    @BeforeEach
    void setUp() {
        templateMapper = Mockito.mock(DocTemplateMapper.class);
        schemeMapper = Mockito.mock(DocSealSchemeMapper.class);
        schemeItemMapper = Mockito.mock(DocSealSchemeItemMapper.class);
        layoutFieldMapper = Mockito.mock(DocLayoutFieldMapper.class);
        taskMapper = Mockito.mock(DocExtractTaskMapper.class);
        resultMapper = Mockito.mock(DocExtractResultMapper.class);
        fileStorageService = Mockito.mock(FileStorageService.class);
        service = new TemplateService(templateMapper, fileStorageService, new ObjectMapper(),
                schemeMapper, schemeItemMapper, layoutFieldMapper, taskMapper, resultMapper);
    }

    @Test
    void 删除模板按级联顺序清空方案布局与抽取任务() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L));
        when(schemeMapper.selectList(any())).thenReturn(List.of(scheme(11L, 900L), scheme(12L, 900L)));
        when(schemeItemMapper.selectList(any())).thenReturn(List.of(item(41L, 11L), item(42L, 12L)));
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of(field(31L, 900L)));
        when(taskMapper.selectList(any())).thenReturn(List.of(task(21L, 900L), task(22L, 900L)));
        when(resultMapper.selectList(any())).thenReturn(List.of(result(71L, 21L), result(72L, 22L)));

        service.delete(900L);

        InOrder order = inOrder(schemeItemMapper, schemeMapper, layoutFieldMapper, resultMapper, taskMapper, templateMapper);
        // 方案条目/抽取结果的主键不是 scheme/task 的 id，删的必须是它们自己的 id
        order.verify(schemeItemMapper).deleteByIds(List.of(41L, 42L));
        order.verify(schemeMapper).deleteByIds(List.of(11L, 12L));
        order.verify(layoutFieldMapper).deleteByIds(List.of(31L));
        order.verify(resultMapper).deleteByIds(List.of(71L, 72L));
        order.verify(taskMapper).deleteByIds(List.of(21L, 22L));
        order.verify(templateMapper).deleteById(900L);
    }

    @Test
    void 方案条目与抽取结果按自己的主键删而不是父id() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L));
        when(schemeMapper.selectList(any())).thenReturn(List.of(scheme(11L, 900L)));
        when(schemeItemMapper.selectList(any())).thenReturn(List.of(item(41L, 11L)));
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of());
        when(taskMapper.selectList(any())).thenReturn(List.of(task(21L, 900L)));
        when(resultMapper.selectList(any())).thenReturn(List.of(result(71L, 21L)));

        service.delete(900L);

        verify(schemeItemMapper).deleteByIds(List.of(41L));
        verify(resultMapper).deleteByIds(List.of(71L));
        // 曾经的 bug：把 schemeIds / taskIds 直接当子表主键删，等于一条都没删掉
        verify(schemeItemMapper, never()).deleteByIds(List.of(11L));
        verify(resultMapper, never()).deleteByIds(List.of(21L));
    }

    @Test
    void 删除不存在的模板抛业务异常且一个字节都不删() {
        when(templateMapper.selectById(901L)).thenReturn(null);

        assertThatThrownBy(() -> service.delete(901L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("模板不存在: 901");

        verifyNoInteractions(schemeMapper, schemeItemMapper, layoutFieldMapper, taskMapper, resultMapper);
        verify(templateMapper, never()).deleteById(anyLong());
    }

    @Test
    void 两个模板并存时只删目标模板的子树() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L));
        // 901 的方案/布局/任务属于另一个模板，按 template_id 查询后不会出现在结果里
        when(schemeMapper.selectList(any())).thenReturn(List.of(scheme(11L, 900L)));
        when(schemeItemMapper.selectList(any())).thenReturn(List.of(item(41L, 11L)));
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of(field(31L, 900L)));
        when(taskMapper.selectList(any())).thenReturn(List.of(task(21L, 900L)));
        when(resultMapper.selectList(any())).thenReturn(List.of(result(71L, 21L)));

        service.delete(900L);

        verify(schemeItemMapper).deleteByIds(List.of(41L));
        verify(schemeMapper).deleteByIds(List.of(11L));
        verify(layoutFieldMapper).deleteByIds(List.of(31L));
        verify(resultMapper).deleteByIds(List.of(71L));
        verify(taskMapper).deleteByIds(List.of(21L));

        // 另一个模板的 id 一次都不该出现在删除参数里
        verify(schemeItemMapper, never()).deleteByIds(List.of(99L));
        verify(templateMapper, never()).deleteById(901L);
    }

    @Test
    void 没有子数据时只删模板自己() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L));
        when(schemeMapper.selectList(any())).thenReturn(List.of());
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of());
        when(taskMapper.selectList(any())).thenReturn(List.of());

        service.delete(900L);

        // 空集合不要拼出 IN () 这种非法 SQL，也不要发多余的四条 delete
        verify(schemeItemMapper, never()).deleteByIds(any());
        verify(schemeMapper, never()).deleteByIds(any());
        verify(layoutFieldMapper, never()).deleteByIds(any());
        verify(resultMapper, never()).deleteByIds(any());
        verify(taskMapper, never()).deleteByIds(any());
        verify(templateMapper).deleteById(900L);
    }

    @Test
    void 默认不删底稿文件_现有调用方行为不变() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L, 151L));
        when(schemeMapper.selectList(any())).thenReturn(List.of());
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of());
        when(taskMapper.selectList(any())).thenReturn(List.of());

        service.delete(900L);

        // 底稿文件是别人的引用对象，默认必须保留
        verify(fileStorageService, never()).delete(any());
        verify(templateMapper).deleteById(900L);
    }

    @Test
    void withFile为true时删底稿且排在级联之后() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L, 151L));
        when(schemeMapper.selectList(any())).thenReturn(List.of(scheme(11L, 900L)));
        when(schemeItemMapper.selectList(any())).thenReturn(List.of(item(41L, 11L)));
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of(field(31L, 900L)));
        when(taskMapper.selectList(any())).thenReturn(List.of(task(21L, 900L)));
        when(resultMapper.selectList(any())).thenReturn(List.of(result(71L, 21L)));

        service.delete(900L, true);

        // 顺序：子表清理 → 模板行 → 底稿文件；反过来会留下悬空引用
        InOrder order = inOrder(schemeItemMapper, schemeMapper, layoutFieldMapper, resultMapper, taskMapper,
                templateMapper, fileStorageService);
        order.verify(schemeItemMapper).deleteByIds(List.of(41L));
        order.verify(schemeMapper).deleteByIds(List.of(11L));
        order.verify(layoutFieldMapper).deleteByIds(List.of(31L));
        order.verify(resultMapper).deleteByIds(List.of(71L));
        order.verify(taskMapper).deleteByIds(List.of(21L));
        order.verify(templateMapper).deleteById(900L);
        order.verify(fileStorageService).delete(151L);
    }

    @Test
    void 模板没有底稿id时withFile为true也不调删除() {
        when(templateMapper.selectById(900L)).thenReturn(template(900L, null));
        when(schemeMapper.selectList(any())).thenReturn(List.of());
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of());
        when(taskMapper.selectList(any())).thenReturn(List.of());

        service.delete(900L, true);

        verify(fileStorageService, never()).delete(any());
        verify(templateMapper).deleteById(900L);
    }

    // ---------- 辅助 ----------

    private static DocTemplate template(long id) {
        return template(id, null);
    }

    private static DocTemplate template(long id, Long docxFileId) {
        DocTemplate template = new DocTemplate();
        template.setId(id);
        template.setName("模板" + id);
        template.setDocxFileId(docxFileId);
        return template;
    }

    private static DocSealScheme scheme(long id, long templateId) {
        DocSealScheme scheme = new DocSealScheme();
        scheme.setId(id);
        scheme.setTemplateId(templateId);
        return scheme;
    }

    private static DocSealSchemeItem item(long id, long schemeId) {
        DocSealSchemeItem item = new DocSealSchemeItem();
        item.setId(id);
        item.setSchemeId(schemeId);
        return item;
    }

    private static DocExtractResult result(long id, long taskId) {
        DocExtractResult result = new DocExtractResult();
        result.setId(id);
        result.setTaskId(taskId);
        return result;
    }

    private static DocLayoutField field(long id, long templateId) {
        DocLayoutField field = new DocLayoutField();
        field.setId(id);
        field.setTemplateId(templateId);
        return field;
    }

    private static DocExtractTask task(long id, long templateId) {
        DocExtractTask task = new DocExtractTask();
        task.setId(id);
        task.setTemplateId(templateId);
        return task;
    }
}
