package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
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
import static org.mockito.Mockito.when;

/**
 * 字段字典：别名一律小写、重复别名不重复追加、新建时排到同类型最后。
 * <p>
 * 这几个规则原来写在 Controller 里（B10 收编），现在由 Service 承担，测试也补在这里。
 */
class DocFieldDictServiceTest {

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
    void 追加别名时统一小写并忽略重复() {
        DocFieldDict dict = new DocFieldDict();
        dict.setId(5L);
        dict.setDocType("invoice");
        dict.setFieldKey("pol");
        dict.setSynonyms("[\"pol\"]");
        when(dictMapper.selectById(5L)).thenReturn(dict);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("alias", List.of("POL", " Port of Loading "));
        DocFieldDict saved = service.addAlias(5L, body);

        // POL 与已有 pol 大小写不同但同义 → 不追加；新别名去空格后小写写入
        assertThat(saved.getSynonyms()).isEqualTo("[\"pol\",\"port of loading\"]");
        verify(dictMapper).updateById(dict);
    }

    @Test
    void 别名条目为空时不写空串只落有效值() {
        DocFieldDict dict = new DocFieldDict();
        dict.setId(6L);
        dict.setSynonyms(null);
        when(dictMapper.selectById(6L)).thenReturn(dict);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("alias", List.of("  ", "B/L No"));
        DocFieldDict saved = service.addAlias(6L, body);

        assertThat(saved.getSynonyms()).isEqualTo("[\"b/l no\"]");
    }

    @Test
    void 字段不存在时拒绝() {
        when(dictMapper.selectById(9L)).thenReturn(null);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("alias", List.of("x"));

        assertThatThrownBy(() -> service.addAlias(9L, body))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("字段不存在: 9");
        verify(dictMapper, never()).updateById(any(DocFieldDict.class));
    }

    @Test
    void 新建字段时键名小写且排到同类型最后() {
        // B25 起不带 templateId 的写法落"种子行"（template_id IS NULL），按 docType 唯一
        when(dictMapper.selectSeedByDocTypeAndKey("invoice", "pol")).thenReturn(null);
        when(dictMapper.selectSeedsByDocType("invoice")).thenReturn(List.of(
                new DocFieldDict(), new DocFieldDict()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("docType", " invoice ");
        body.put("fieldKey", "POL");
        body.put("label", "装货港");
        body.put("synonyms", List.of("PORT OF LOADING", "pol"));
        DocFieldDict saved = service.save(body);

        ArgumentCaptor<DocFieldDict> captor = ArgumentCaptor.forClass(DocFieldDict.class);
        verify(dictMapper).insert(captor.capture());
        assertThat(captor.getValue().getDocType()).isEqualTo("invoice");
        assertThat(captor.getValue().getFieldKey()).isEqualTo("pol");
        assertThat(captor.getValue().getTemplateId()).isNull();
        // 别名去重后只剩一条
        assertThat(saved.getSynonyms()).isEqualTo("[\"port of loading\",\"pol\"]");
        assertThat(saved.getSortNo()).isEqualTo(3);
    }
}
