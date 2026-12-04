package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模板名称唯一：同名不得再建，且必须在落盘之前拒绝。
 */
class TemplateServiceNameUniqueTest {

    private static final Path FIXTURE =
            Paths.get("..", "test", "fixtures", "sample-template-clean.docx");

    private DocTemplateMapper mapper;
    private FileStorageService fileStorageService;
    private TemplateService service;
    private MultipartFile docx;

    @BeforeEach
    void setUp() {
        mapper = Mockito.mock(DocTemplateMapper.class);
        fileStorageService = Mockito.mock(FileStorageService.class);
        service = new TemplateService(mapper, fileStorageService, new ObjectMapper(),
                Mockito.mock(com.example.oa.business.document.mapper.DocSealSchemeMapper.class),
                Mockito.mock(com.example.oa.business.document.mapper.DocSealSchemeItemMapper.class),
                Mockito.mock(com.example.oa.business.document.mapper.DocLayoutFieldMapper.class),
                Mockito.mock(com.example.oa.business.document.mapper.DocExtractTaskMapper.class),
                Mockito.mock(com.example.oa.business.document.mapper.DocExtractResultMapper.class));
        docx = Mockito.mock(MultipartFile.class);
        when(docx.isEmpty()).thenReturn(false);
        when(docx.getOriginalFilename()).thenReturn("tpl.docx");
    }

    @Test
    void 同名模板拒绝创建且不落盘() throws Exception {
        when(mapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.create(docx, "TPL-001", "会议纪要模板", "NOTICE", "u1"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("模板名称已存在: 会议纪要模板");

        verify(fileStorageService, never()).store(any(), anyString(), anyString());
    }

    @Test
    void 名称不重复时正常建档() throws Exception {
        when(mapper.selectCount(any())).thenReturn(0L);
        DocFile stored = new DocFile();
        stored.setId(11L);
        stored.setFilePath("templates/20261203/tpl.docx");
        when(fileStorageService.store(any(), eq("templates"), eq("u1"))).thenReturn(stored);
        when(fileStorageService.pathOf(stored)).thenReturn(FIXTURE);

        DocTemplate template = service.create(docx, "TPL-001", "会议纪要模板", "NOTICE", "u1");

        assertThat(template.getId()).isNull();
        assertThat(template.getName()).isEqualTo("会议纪要模板");
        assertThat(template.getDocxFileId()).isEqualTo(11L);
        assertThat(template.getFieldMap()).contains("{");
        verify(mapper).insert(any(DocTemplate.class));
    }
}
