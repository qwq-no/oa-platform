package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.business.document.vo.DictCopyResultVO;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * B25：字典改为「一个模板一个字典」。
 * <p>
 * 这些断言同时钉住四件事：模板之间不串味、种子行只供复制、复制要逐条确认且只认字段名一致的条目、
 * 同一 (template_id, field_key) 覆盖而不是插第二条。
 */
class TemplateDictScopeTest {

    private DocFieldDictMapper dictMapper;
    private DocTemplateMapper templateMapper;
    private DocLayoutFieldMapper layoutFieldMapper;
    private DocFieldDictService service;

    @BeforeEach
    void setUp() {
        dictMapper = Mockito.mock(DocFieldDictMapper.class);
        templateMapper = Mockito.mock(DocTemplateMapper.class);
        layoutFieldMapper = Mockito.mock(DocLayoutFieldMapper.class);
        service = new DocFieldDictService(dictMapper, templateMapper, layoutFieldMapper, new ObjectMapper());
    }

    @Test
    void 模板A的字典不影响模板B() {
        when(dictMapper.selectByTemplateId(12L)).thenReturn(List.of(
                dict(1L, 12L, "contractno", "合同编号", "[\"contract\"]")));
        when(dictMapper.selectByTemplateId(18L)).thenReturn(List.of(
                dict(2L, 18L, "vessel", "船名", null)));

        List<DocFieldDict> a = service.list(12L, null);
        List<DocFieldDict> b = service.list(18L, null);

        assertThat(a).extracting(DocFieldDict::getFieldKey).containsExactly("contractno");
        assertThat(b).extracting(DocFieldDict::getFieldKey).containsExactly("vessel");
        // 交叉断言：A 的键不出现在 B，B 的标签不出现在 A
        assertThat(b).noneMatch(d -> "contractno".equals(d.getFieldKey()));
        assertThat(a).noneMatch(d -> "船名".equals(d.getLabel()));
        assertThat(a).allMatch(d -> Long.valueOf(12L).equals(d.getTemplateId()));
        assertThat(b).allMatch(d -> Long.valueOf(18L).equals(d.getTemplateId()));
    }

    @Test
    void save同模板同键覆盖且不同模板同键各存一条() {
        when(templateMapper.selectById(12L)).thenReturn(template(12L, "BL"));
        when(templateMapper.selectById(18L)).thenReturn(template(18L, "CONTRACT"));
        DocFieldDict existing = dict(100L, 12L, "contractno", "合同编号", "[\"contract\"]");
        existing.setSortNo(5);
        when(dictMapper.selectByTemplateAndKey(12L, "contractno")).thenReturn(existing);
        when(dictMapper.selectByTemplateAndKey(18L, "contractno")).thenReturn(null);
        when(dictMapper.selectByTemplateId(18L)).thenReturn(List.of());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateId", 12L);
        body.put("fieldKey", "ContractNo");
        body.put("label", "合同编号");
        body.put("synonyms", List.of("CONTRACT NO", "contract"));
        DocFieldDict updated = service.save(body);

        // 同模板同键：更新既有行，不插第二条
        assertThat(updated.getId()).isEqualTo(100L);
        assertThat(updated.getSynonyms()).isEqualTo("[\"contract no\",\"contract\"]");
        verify(dictMapper).updateById(existing);
        verify(dictMapper, never()).insert(any(DocFieldDict.class));

        // 另一个模板的同名键：各自插一条，互不覆盖
        body.put("templateId", 18L);
        service.save(body);

        ArgumentCaptor<DocFieldDict> captor = ArgumentCaptor.forClass(DocFieldDict.class);
        verify(dictMapper).insert(captor.capture());
        assertThat(captor.getValue().getTemplateId()).isEqualTo(18L);
        assertThat(captor.getValue().getDocType()).isEqualTo("CONTRACT");
        assertThat(captor.getValue().getFieldKey()).isEqualTo("contractno");
    }

    @Test
    void 复制字典未确认时直接拒绝且不碰库() {
        assertThatThrownBy(() -> service.copyFrom(12L, 18L, List.of(1L, 2L), false))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("confirm=true");
        verifyNoInteractions(dictMapper, templateMapper, layoutFieldMapper);
    }

    @Test
    void 只复制字段名完全一致且被选中的条目并带上别名() {
        when(templateMapper.selectById(12L)).thenReturn(template(12L, "BL"));
        when(templateMapper.selectById(18L)).thenReturn(template(18L, "CONTRACT"));

        // 目标模板：已有一个"合同编号"字段，另有识别出的"船名"；没有"卸货港"
        when(dictMapper.selectByTemplateId(12L)).thenReturn(List.of(
                dict(900L, 12L, "contractno", "合同编号", "[\"contract\"]")));
        when(layoutFieldMapper.selectList(any())).thenReturn(List.of(
                layoutField("合同编号"), layoutField("船名")));

        // 源模板：四条，选中三条；其中"卸货港"目标模板没有这个字段名
        when(dictMapper.selectByTemplateId(18L)).thenReturn(List.of(
                dict(1L, 18L, "contractno", "合同编号", "[\"contract no\"]"),
                dict(2L, 18L, "vessel", "船名", "[\"vessel name\"]"),
                dict(3L, 18L, "pod", "卸货港", null),
                dict(4L, 18L, "shipper", "发货人", null)));

        DictCopyResultVO result = service.copyFrom(12L, 18L, List.of(1L, 2L, 3L), true);

        assertThat(result.getMerged()).isEqualTo(1);
        assertThat(result.getCopied()).isEqualTo(1);
        assertThat(result.getSkipped()).isEqualTo(1);
        assertThat(result.getSkippedIds()).containsExactly(3L);

        // 同名字段只补别名，不插重复字段
        ArgumentCaptor<DocFieldDict> updateCaptor = ArgumentCaptor.forClass(DocFieldDict.class);
        verify(dictMapper).updateById(updateCaptor.capture());
        assertThat(updateCaptor.getValue().getId()).isEqualTo(900L);
        assertThat(updateCaptor.getValue().getSynonyms()).isEqualTo("[\"contract\",\"contract no\"]");

        // 目标模板识别出但没有字典行的字段：整条复制，别名一并带过去
        ArgumentCaptor<DocFieldDict> insertCaptor = ArgumentCaptor.forClass(DocFieldDict.class);
        verify(dictMapper).insert(insertCaptor.capture());
        DocFieldDict copy = insertCaptor.getValue();
        assertThat(copy.getTemplateId()).isEqualTo(12L);
        assertThat(copy.getDocType()).isEqualTo("BL");
        assertThat(copy.getFieldKey()).isEqualTo("vessel");
        assertThat(copy.getLabel()).isEqualTo("船名");
        assertThat(copy.getSynonyms()).isEqualTo("[\"vessel name\"]");
    }

    @Test
    void 迁移后种子行按docType仍可查且不混进模板字典() {
        when(dictMapper.selectSeedsByDocType("BL")).thenReturn(List.of(
                seed(500L, "BL", "contractno", "合同编号")));
        when(dictMapper.selectByTemplateId(12L)).thenReturn(List.of(
                dict(1L, 12L, "contractno", "合同编号", null)));

        List<DocFieldDict> seeds = service.list(null, "BL");
        List<DocFieldDict> ofTemplate = service.list(12L, null);

        assertThat(seeds).hasSize(1);
        assertThat(seeds.get(0).getTemplateId()).isNull();
        assertThat(ofTemplate).hasSize(1);
        assertThat(ofTemplate.get(0).getTemplateId()).isEqualTo(12L);
    }

    @Test
    void 两个定位参数都不给时报错() {
        assertThatThrownBy(() -> service.list(null, " "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("templateId");
    }

    // ---------- 小工具 ----------

    private static DocTemplate template(Long id, String docType) {
        DocTemplate template = new DocTemplate();
        template.setId(id);
        template.setDocType(docType);
        return template;
    }

    private static DocFieldDict dict(Long id, Long templateId, String key, String label, String synonyms) {
        DocFieldDict dict = new DocFieldDict();
        dict.setId(id);
        dict.setTemplateId(templateId);
        dict.setFieldKey(key);
        dict.setLabel(label);
        dict.setSynonyms(synonyms);
        return dict;
    }

    private static DocFieldDict seed(Long id, String docType, String key, String label) {
        DocFieldDict dict = new DocFieldDict();
        dict.setId(id);
        dict.setDocType(docType);
        dict.setFieldKey(key);
        dict.setLabel(label);
        return dict;
    }

    private static DocLayoutField layoutField(String label) {
        DocLayoutField field = new DocLayoutField();
        field.setLabel(label);
        return field;
    }
}
