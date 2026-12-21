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
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 识别层质量回归（B21）：真实开题报告样本 → 锚点必须可用。
 * <p>
 * 治的是三个实测问题：没有纸面坐标却标成 {@code BOX}、同一单元格文字拼三遍当标签、
 * 字典按 docType 过滤导致全盘不命中。坐标那一步用 mock 顶替 Gotenberg，
 * B108 起只喂部分字段坐标，没坐标的字段必须被过滤掉（连 AI 起键都不进）。
 */
class DetectQualityTest {

    private static final Path FIXTURE =
            Paths.get("..", "test", "fixtures", "detect", "kaiti-desensitized.docx");

    private static List<DocLayoutField> fields;
    private static AiKeySuggester suggester;

    @BeforeAll
    static void detectOnce() throws Exception {
        DocTemplate template = new DocTemplate();
        template.setId(18L);
        template.setName("开题报告");
        template.setDocType("CONTRACT");
        template.setDocxFileId(488L);

        TemplateService templateService = mock(TemplateService.class);
        when(templateService.require(anyLong())).thenReturn(template);

        DocFile file = new DocFile();
        file.setId(488L);
        FileStorageService fileStorage = mock(FileStorageService.class);
        when(fileStorage.require(anyLong())).thenReturn(file);
        when(fileStorage.pathOf(any())).thenReturn(FIXTURE);

        DocFieldDictMapper dictMapper = mock(DocFieldDictMapper.class);
        when(dictMapper.selectByTemplateId(any())).thenReturn(List.of(
                dict("CONTRACT", "班级", "className", "[\"班级\"]"),
                dict("BL", "姓名", "studentName", "[\"学生姓名\"]")));

        AnchorGeoLocator geo = mock(AnchorGeoLocator.class);
        // B116：顶部六个真空白字段都给坐标，其余标签必须已被扫描/几何规则过滤掉
        Set<String> locatedLabels = Set.of("学生姓名", "学号", "班级", "教师姓名", "职称", "系别");
        when(geo.locate(any(), anyList(), anyString())).thenAnswer(invocation -> {
            List<DocLayoutField> list = invocation.getArgument(1);
            int located = 0;
            for (DocLayoutField f : list) {
                if (locatedLabels.contains(f.getLabel())) {
                    // 每个字段给不同坐标，避免坐标去重把测试里的假数据当成同一格
                    f.setPosX(BigDecimal.valueOf(10 + located * 12));
                    f.setPosY(BigDecimal.valueOf(10 + located * 3));
                    f.setPosW(BigDecimal.valueOf(15));
                    f.setPosH(BigDecimal.valueOf(4));
                    located++;
                }
            }
            return located;
        });
        when(geo.detectCellAnchors(any(), anyString())).thenReturn(List.of());
        when(geo.dropFieldsCoveringText(any(), anyList(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(1));

        // B23：模型建议不参与本测试（离线），返回空建议，键保持为空
        suggester = mock(AiKeySuggester.class);
        when(suggester.suggest(any(), anyList())).thenReturn(java.util.Map.of());

        TemplateDetectService service = new TemplateDetectService(
                new DocGridParser(), new BlankAnchorScanner(), geo,
                fileStorage, templateService, dictMapper, new ObjectMapper(), suggester);
        fields = service.detect(18L);
    }

    private static DocFieldDict dict(String docType, String label, String key, String synonyms) {
        DocFieldDict d = new DocFieldDict();
        d.setDocType(docType);
        d.setLabel(label);
        d.setFieldKey(key);
        d.setSynonyms(synonyms);
        return d;
    }

    @Test
    void BOX锚点必须都有坐标() {
        List<DocLayoutField> boxes = fields.stream()
                .filter(f -> DocLayoutField.BIND_BOX.equals(f.getBindType()))
                .toList();
        assertThat(boxes).isNotEmpty();
        long missing = boxes.stream().filter(f -> f.getPosX() == null || f.getPosY() == null
                || f.getPosW() == null || f.getPosH() == null).count();
        assertThat(missing).as("没有坐标的 BOX 数量").isZero();
    }

    @Test
    void 识别结果中不存在无坐标字段() {
        assertThat(fields).isNotEmpty();
        assertThat(fields).allSatisfy(f -> {
            assertThat(f.getBindType()).isEqualTo(DocLayoutField.BIND_BOX);
            assertThat(f.getPosX()).isNotNull().isPositive();
            assertThat(f.getPosY()).isNotNull().isPositive();
            assertThat(f.getPosW()).isNotNull().isPositive();
            assertThat(f.getPosH()).isNotNull().isPositive();
        });
        // 不再有 CELL/TEXT 降级字段
        assertThat(fields.stream().filter(f -> DocLayoutField.BIND_CELL.equals(f.getBindType())
                || DocLayoutField.BIND_TEXT.equals(f.getBindType()))).isEmpty();
    }

    @Test
    void 开题报告只识别顶部六个空白字段() {
        assertThat(fields).extracting(DocLayoutField::getLabel)
                .containsExactlyInAnyOrder("学生姓名", "学号", "班级", "教师姓名", "职称", "系别");
        // 有字的标签格/正文/流程图/签名区不再产出字段
        assertThat(fields).extracting(DocLayoutField::getLabel)
                .doesNotContain("开题综述", "客户端", "客户端的实现", "视频采集处理",
                        "视频传输方案", "点击登陆", "课题时间表", "评审老师签字");
    }

    @Test
    void 命中字典的标签不进入AI起键() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(suggester).suggest(any(), captor.capture());
        assertThat(captor.getValue()).containsExactlyInAnyOrder("学号", "职称", "系别");
        assertThat(captor.getValue()).doesNotContain("学生姓名", "班级", "教师姓名");
    }

    @Test
    void 标签里不能出现重复三连() {
        assertThat(fields).allSatisfy(f -> {
            String label = f.getLabel();
            if (label != null) {
                assertThat(hasRepeatedUnit(label, 3))
                        .as("标签重复三连: " + label).isFalse();
            }
        });
        // 真实样本里那个"开题综述"单元格，曾被拼成三份，且属于有字标签格
        assertThat(fields).extracting(DocLayoutField::getLabel).doesNotContain("开题综述");
    }

    @Test
    void 未命中字典时键为空且标签保留() {
        DocLayoutField studentId = fields.stream()
                .filter(f -> "学号".equals(f.getLabel()))
                .findFirst().orElseThrow();
        assertThat(studentId.getFieldKey()).isNull();
        assertThat(studentId.getDictMatched()).isFalse();
        assertThat(studentId.getLabel()).isEqualTo("学号");
    }

    @Test
    void 命中字典与别名时带出英文键() {
        DocLayoutField className = fields.stream()
                .filter(f -> "班级".equals(f.getLabel()))
                .findFirst().orElseThrow();
        assertThat(className.getFieldKey()).isEqualTo("className");
        assertThat(className.getDictMatched()).isTrue();

        // "学生姓名" 靠别名命中字典里的"姓名"，不是靠 fieldKey 猜
        DocLayoutField studentName = fields.stream()
                .filter(f -> "学生姓名".equals(f.getLabel()))
                .findFirst().orElseThrow();
        assertThat(studentName.getFieldKey()).isEqualTo("studentName");
        assertThat(studentName.getDictMatched()).isTrue();
    }

    @Test
    void 重复片段压成一份() {
        assertThat(TemplateDetectService.cleanDetectedLabel("开题综述开题综述开题综述"))
                .isEqualTo("开题综述");
        assertThat(TemplateDetectService.cleanDetectedLabel("合同编号合同编号"))
                .isEqualTo("合同编号");
        assertThat(TemplateDetectService.cleanDetectedLabel("学生姓名")).isEqualTo("学生姓名");
    }

    @Test
    void 超长标签按最长有效前缀截断() {
        String longLabel = "客户端的实现视频采集处理视频传输方案补充说明文字内容概述";
        String cleaned = TemplateDetectService.cleanDetectedLabel(longLabel);
        assertThat(cleaned).hasSize(24);
        assertThat(longLabel).startsWith(cleaned);
    }

    /** 标签里是否存在某个片段连续重复至少 times 次 */
    private static boolean hasRepeatedUnit(String label, int times) {
        int n = label.length();
        for (int unitLen = 1; unitLen * times <= n; unitLen++) {
            for (int at = 0; at + unitLen * times <= n; at++) {
                String unit = label.substring(at, at + unitLen);
                String repeated = unit.repeat(times);
                if (label.startsWith(repeated, at)) {
                    return true;
                }
            }
        }
        return false;
    }
}
