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

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * B27：识别规则跨字典复用（D-16）。
 * <p>
 * 口径：本模板字典最高优先 → 全库取出现次数最多的键 → 次数相同取行 id 最小者
 * → 全库都没有才交模型。这些用例把四个分支逐个钉住，其中"平手"一条专门把
 * id 较大的行排在前面返回，防止实现偷偷依赖 {@code selectList} 的顺序。
 */
class CrossTemplateDictTest {

    private static final long TEMPLATE_ID = 1L;

    @TempDir
    Path tempDir;

    private TemplateDetectService serviceFor(Path docx, AiKeySuggester suggester,
                                             List<DocFieldDict> own, List<DocFieldDict> outside)
            throws Exception {
        DocTemplate template = new DocTemplate();
        template.setId(TEMPLATE_ID);
        template.setName("跨字典样本");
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
        when(dictMapper.selectByTemplateId(any())).thenReturn(own);
        when(dictMapper.selectOutsideTemplate(any())).thenReturn(outside);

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

    private static DocFieldDict dict(Long id, Long templateId, String label, String key) {
        DocFieldDict d = new DocFieldDict();
        d.setId(id);
        d.setTemplateId(templateId);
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
    void 标签只出现在别的模板时复用那边的键() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        Path docx = twoCellDocx("卸货港");

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(),
                List.of(dict(139L, 12L, "卸货港", "pod"))).detect(TEMPLATE_ID);

        DocLayoutField field = fieldOf(fields, "卸货港");
        assertThat(field.getFieldKey()).isEqualTo("pod");
        assertThat(field.getDictMatched()).isTrue();
        assertThat(field.getAiSuggested()).isFalse();
        assertThat(field.getContentTemplate()).isEqualTo("${pod}");
        // 能复用就不该再花钱问模型
        verifyNoInteractions(suggester);
    }

    @Test
    void 全库多个键时取出现次数最多的那个() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        Path docx = twoCellDocx("目的港");

        // 真实数据那对：pod 6 次 vs placeOfDelivery 2 次
        List<DocFieldDict> outside = List.of(
                dict(68L, 12L, "目的港", "pod"),
                dict(69L, 12L, "目的港", "pod"),
                dict(70L, 13L, "目的港", "pod"),
                dict(71L, 14L, "目的港", "pod"),
                dict(141L, 15L, "目的港", "pod"),
                dict(143L, 16L, "目的港", "pod"),
                dict(139L, 17L, "目的港", "placeOfDelivery"),
                dict(140L, 18L, "目的港", "placeOfDelivery"));

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(), outside).detect(TEMPLATE_ID);

        assertThat(fieldOf(fields, "目的港").getFieldKey()).isEqualTo("pod");
        verifyNoInteractions(suggester);
    }

    @Test
    void 次数平手时取行id最小者而不看查询顺序() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        Path docx = twoCellDocx("目的港");

        // 两个键各 2 次；id 较大的 placeOfDelivery（200/201）排在返回列表**前面**
        List<DocFieldDict> outside = List.of(
                dict(200L, 12L, "目的港", "placeOfDelivery"),
                dict(201L, 13L, "目的港", "placeOfDelivery"),
                dict(68L, 14L, "目的港", "pod"),
                dict(69L, 15L, "目的港", "pod"));

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(), outside).detect(TEMPLATE_ID);

        // pod 的 id 更小 → 按 id 定序必须选 pod，而不是列表里先出现的 placeOfDelivery
        assertThat(fieldOf(fields, "目的港").getFieldKey()).isEqualTo("pod");
    }

    @Test
    void 本模板与全库多数冲突时本模板优先() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        Path docx = twoCellDocx("目的港");

        List<DocFieldDict> own = List.of(dict(5L, TEMPLATE_ID, "目的港", "dischargePort"));
        List<DocFieldDict> outside = List.of(
                dict(68L, 12L, "目的港", "pod"),
                dict(69L, 12L, "目的港", "pod"),
                dict(70L, 13L, "目的港", "pod"),
                dict(71L, 14L, "目的港", "pod"),
                dict(72L, 15L, "目的港", "pod"),
                dict(73L, 16L, "目的港", "pod"));

        List<DocLayoutField> fields = serviceFor(docx, suggester, own, outside).detect(TEMPLATE_ID);

        assertThat(fieldOf(fields, "目的港").getFieldKey()).isEqualTo("dischargePort");
    }

    @Test
    void 种子行也参与复用() throws Exception {
        AiKeySuggester suggester = mock(AiKeySuggester.class);
        Path docx = twoCellDocx("合同编号");

        // template_id = NULL 的种子行：B25 之后不再参与本模板匹配，B27 起参与"全库"复用
        List<DocFieldDict> outside = List.of(dict(500L, null, "合同编号", "contractno"));

        List<DocLayoutField> fields = serviceFor(docx, suggester, List.of(), outside).detect(TEMPLATE_ID);

        DocLayoutField field = fieldOf(fields, "合同编号");
        assertThat(field.getFieldKey()).isEqualTo("contractno");
        assertThat(field.getDictMatched()).isTrue();
        verifyNoInteractions(suggester);
    }
}
