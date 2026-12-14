package com.example.oa.business.document.service;

import com.example.oa.business.document.detect.AnchorGeoLocator;
import com.example.oa.business.document.detect.BlankAnchorScanner;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.mapper.DocFieldDictMapper;
import com.example.oa.business.document.support.GotenbergProbe;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 模板识别全流程：扫锚点 → 反查纸面坐标 → 返回带百分比矩形的字段。
 * <p>
 * 用真实的托书模板；Gotenberg 没起时跳过（坐标那段会在测试里被跳过判断兜住）。
 */
class TemplateDetectGeoTest {

    private static final Path TEMPLATE =
            Paths.get("..", "test", "fixtures", "blank-templates", "订舱托书模板.docx");

    @Test
    void 识别结果带上纸面矩形() throws Exception {
        assumeTrue(Files.exists(TEMPLATE), "模板文件不存在，跳过");
        GotenbergProbe.assumeAvailable();
        Path temp = Files.createTempFile("tpl-", ".docx");
        Files.write(temp, Files.readAllBytes(TEMPLATE));

        try {
            DocTemplate template = new DocTemplate();
            template.setId(1L);
            template.setName("托书");
            template.setDocType("BL");
            template.setDocxFileId(9L);

            TemplateService templateService = mock(TemplateService.class);
            when(templateService.require(anyLong())).thenReturn(template);

            DocFile file = new DocFile();
            file.setId(9L);
            FileStorageService fileStorage = mock(FileStorageService.class);
            when(fileStorage.require(anyLong())).thenReturn(file);
            when(fileStorage.pathOf(any())).thenReturn(temp);

            DocFieldDictMapper dictMapper = mock(DocFieldDictMapper.class);
            when(dictMapper.selectByTemplateId(any())).thenReturn(List.of());

            AiKeySuggester suggester = mock(AiKeySuggester.class);
            when(suggester.suggest(any(), any())).thenReturn(java.util.Map.of());

            PdfConvertService convert = new PdfConvertService();
            setField(convert, "gotenbergUrl", GotenbergProbe.url());
            setField(convert, "timeoutSeconds", 60);

            TemplateDetectService service = new TemplateDetectService(
                    new DocGridParser(), new BlankAnchorScanner(), new AnchorGeoLocator(convert),
                    fileStorage, templateService, dictMapper, new ObjectMapper(), suggester);

            List<DocLayoutField> fields = service.detect(1L);

            assertThat(fields).isNotEmpty();
            long withGeometry = fields.stream().filter(f -> f.getPosX() != null).count();
            System.out.println("DEBUG 识别 " + fields.size() + " 个锚点，其中 " + withGeometry + " 个有纸面坐标");

            assertThat(withGeometry).isPositive();
            fields.stream().filter(f -> f.getPosX() != null).forEach(f -> {
                assertThat(f.getPage()).isEqualTo(1);
                assertThat(f.getPosX().floatValue()).isBetween(0f, 100f);
                assertThat(f.getPosW().floatValue()).isPositive();
            });
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void setField(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
