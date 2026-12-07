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

import java.math.BigDecimal;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 识别层质量回归（B21）：真实开题报告样本 → 锚点必须可用。
 * <p>
 * 治的是三个实测问题：没有纸面坐标却标成 {@code BOX}、同一单元格文字拼三遍当标签、
 * 字典按 docType 过滤导致全盘不命中。坐标那一步用 mock 顶替 Gotenberg，
 * 只喂部分字段坐标，剩下的正好用来验"没有坐标就不许是 BOX"。
 */
class DetectQualityTest {

    private static final Path FIXTURE =
            Paths.get("..", "test", "fixtures", "detect", "kaiti-desensitized.docx");

    private static List<DocLayoutField> fields;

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
                dict("CONTRACT", "合同编号", "contractNo", "[\"合同编号\",\"合同号\"]"),
                dict("BL", "船名", "vessel", "[\"Ocean Vessel\",\"Vessel\"]")));

        AnchorGeoLocator geo = mock(AnchorGeoLocator.class);
        // 只给"学生姓名/学号"两类发坐标；其余字段保持无坐标，交给识别层降级
        when(geo.locate(any(), anyList(), anyString())).thenAnswer(invocation -> {
            List<DocLayoutField> list = new ArrayList<>(invocation.getArgument(1));
            int located = 0;
            for (DocLayoutField f : list) {
                if ("学生姓名".equals(f.getLabel()) || "学号".equals(f.getLabel())) {
                    f.setPosX(BigDecimal.valueOf(20));
                    f.setPosY(BigDecimal.valueOf(10));
                    f.setPosW(BigDecimal.valueOf(15));
                    f.setPosH(BigDecimal.valueOf(4));
                    located++;
                }
            }
            return located;
        });
        when(geo.detectCellAnchors(any(), anyString())).thenReturn(List.of());

        // B23：模型建议不参与本测试（离线），返回空建议，键保持为空
        AiKeySuggester suggester = mock(AiKeySuggester.class);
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
    void 无坐标的锚点退回结构绑定() {
        List<DocLayoutField> demoted = fields.stream()
                .filter(f -> DocLayoutField.BIND_CELL.equals(f.getBindType()))
                .filter(f -> f.getCharStart() != null && f.getCharLen() != null)
                .toList();
        assertThat(demoted).isNotEmpty();
        assertThat(demoted).allSatisfy(f -> {
            assertThat(f.getPosX()).isNull();
            assertThat(f.getBindType()).isNotEqualTo(DocLayoutField.BIND_BOX);
        });
        // 真实样本里"开题综述"单元格那批锚点就是被这条规则兜住的
        assertThat(demoted).anySatisfy(f -> assertThat(f.getLabel()).isEqualTo("开题综述"));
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
        // 真实样本里那个"开题综述"单元格，曾被拼成三份
        assertThat(fields).anySatisfy(f -> assertThat(f.getLabel()).isEqualTo("开题综述"));
    }

    @Test
    void 未命中字典时键为空且标签保留() {
        DocLayoutField classField = fields.stream()
                .filter(f -> "班级".equals(f.getLabel()))
                .findFirst().orElseThrow();
        assertThat(classField.getFieldKey()).isNull();
        assertThat(classField.getDictMatched()).isFalse();
        assertThat(classField.getLabel()).isEqualTo("班级");
    }

    @Test
    void 命中字典与别名时带出英文键() {
        DocLayoutField contractNo = fields.stream()
                .filter(f -> "合同编号".equals(f.getLabel()))
                .findFirst().orElseThrow();
        assertThat(contractNo.getFieldKey()).isEqualTo("contractNo");
        assertThat(contractNo.getDictMatched()).isTrue();

        // 英文单证的标签靠别名命中，不是靠 fieldKey 猜
        DocLayoutField vessel = fields.stream()
                .filter(f -> "Ocean Vessel".equals(f.getLabel()))
                .findFirst().orElseThrow();
        assertThat(vessel.getFieldKey()).isEqualTo("vessel");
        assertThat(vessel.getDictMatched()).isTrue();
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
