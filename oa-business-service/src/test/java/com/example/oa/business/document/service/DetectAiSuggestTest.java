package com.example.oa.business.document.service;

import com.example.oa.business.document.detect.AnchorGeoLocator;
import com.example.oa.business.document.detect.BlankAnchorScanner;
import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 识别链路接入英文键建议（B23）：字典优先、模型兜底、模型挂了也不能影响识别。
 * <p>
 * 样本是测试里现搭的最小 docx（一张两列表：标签 | 空值格），只验接口行为，
 * 不依赖真实模板与真实模型。
 */
class DetectAiSuggestTest {

    @TempDir
    Path tempDir;

    private TemplateDetectService serviceFor(Path docx, AiKeySuggester suggester, List<DocFieldDict> dicts)
            throws Exception {
        DocTemplate template = new DocTemplate();
        template.setId(1L);
        template.setName("最小样本");
        template.setDocType("CONTRACT");
        template.setDocxFileId(9L);

        TemplateService templateService = mock(TemplateService.class);
        when(templateService.require(anyLong())).thenReturn(template);

        DocFile file = new DocFile();
        file.setId(9L);
        FileStorageService fileStorage = mock(FileStorageService.class);
        when(fileStorage.require(anyLong())).thenReturn(file);
        when(fileStorage.pathOf(any())).thenReturn(docx);

        DocFieldDictMapper dictMapper = mock(DocFieldDictMapper.class);
        when(dictMapper.selectByTemplateId(any())).thenReturn(dicts);

        AnchorGeoLocator geo = mock(AnchorGeoLocator.class);
        // B108：识别结果只保留有坐标的字段，这里给样本锚点补上纸面坐标
        when(geo.locate(any(), anyList(), anyString())).thenAnswer(invocation -> {
            List<DocLayoutField> list = invocation.getArgument(1);
            for (DocLayoutField f : list) {
                f.setPosX(BigDecimal.valueOf(20));
                f.setPosY(BigDecimal.valueOf(10));
                f.setPosW(BigDecimal.valueOf(15));
                f.setPosH(BigDecimal.valueOf(4));
            }
            return list.size();
        });
        when(geo.detectCellAnchors(any(), anyString())).thenReturn(List.of());
        when(geo.dropFieldsCoveringText(any(), anyList(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(1));

        return new TemplateDetectService(new DocGridParser(), new BlankAnchorScanner(), geo,
                fileStorage, templateService, dictMapper, new ObjectMapper(), suggester);
    }

    /** 一张两列表：第一行 标签 | 空值，识别层会把它当成"标签 + 落点" */
    private Path twoCellDocx(String label) throws Exception {
        Path path = tempDir.resolve("label-" + Math.abs(label.hashCode()) + ".docx");
        try (XWPFDocument doc = new XWPFDocument()) {
            XWPFTable table = doc.createTable(1, 2);
            table.getRow(0).getCell(0).setText(label);
            table.getRow(0).getCell(1).setText("");
            try (var out = Files.newOutputStream(path)) {
                doc.write(out);
            }
        }
        return path;
    }

    private static DocFieldDict dict(String label, String key) {
        DocFieldDict d = new DocFieldDict();
        d.setDocType("CONTRACT");
        d.setLabel(label);
        d.setFieldKey(key);
        d.setSynonyms("[]");
        return d;
    }

    private static DocLayoutField fieldOf(List<DocLayoutField> fields, String label) {
        return fields.stream().filter(f -> label.equals(f.getLabel())).findFirst()
                .orElseThrow(() -> new AssertionError("没有识别出字段：" + label));
    }

    @Test
    void 命中字典的标签不调AI() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        Path docx = twoCellDocx("合同编号");

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(dict("合同编号", "contractNo")))
                .detect(1L);

        DocLayoutField field = fieldOf(fields, "合同编号");
        assertThat(field.getFieldKey()).isEqualTo("contractNo");
        assertThat(field.getDictMatched()).isTrue();
        assertThat(field.getAiSuggested()).isFalse();
        verifyNoInteractions(suggester);
    }

    @Test
    void 未命中的标签批量调用一次并写入键() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        when(suggester.suggest(any(), anyList())).thenReturn(Map.of("班级", "className"));
        Path docx = twoCellDocx("班级");

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(dict("合同编号", "contractNo")))
                .detect(1L);

        DocLayoutField field = fieldOf(fields, "班级");
        assertThat(field.getFieldKey()).isEqualTo("className");
        assertThat(field.getAiSuggested()).isTrue();
        assertThat(field.getContentTemplate()).isEqualTo("${className}");
        assertThat(field.getDictMatched()).isFalse();

        // 一次批量、只送未命中的标签；命中字典的"合同编号"不在里面
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(suggester, times(1)).suggest(any(), captor.capture());
        assertThat(captor.getValue()).containsExactly("班级");
    }

    @Test
    void AI异常时识别照常返回且键为空() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        when(suggester.suggest(any(), anyList())).thenThrow(new IllegalStateException("ai-service 不可用"));
        Path docx = twoCellDocx("班级");

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(dict("合同编号", "contractNo")))
                .detect(1L);

        DocLayoutField field = fieldOf(fields, "班级");
        assertThat(field.getFieldKey()).isNull();
        assertThat(field.getAiSuggested()).isFalse();
        assertThat(field.getLabel()).isEqualTo("班级");
        // 确实问过模型（走了降级分支，不是根本没调用）
        verify(suggester, times(1)).suggest(any(), anyList());
    }
}
