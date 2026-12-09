package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocArchive;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocArchiveMapper;
import com.example.oa.business.document.mapper.DocArchiveSeqMapper;
import com.example.oa.business.document.mapper.DocFileMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B63 归档登记：取号、幂等、类别/保管期、未关联模板时的题名。 */
class ArchiveRegistrarTest {

    private DocArchiveMapper archiveMapper;
    private DocArchiveSeqMapper seqMapper;
    private DocFileMapper docFileMapper;
    private DocTemplateMapper templateMapper;
    private ArchiveRegistrar registrar;

    @BeforeEach
    void setUp() {
        archiveMapper = mock(DocArchiveMapper.class);
        seqMapper = mock(DocArchiveSeqMapper.class);
        docFileMapper = mock(DocFileMapper.class);
        templateMapper = mock(DocTemplateMapper.class);
        registrar = new ArchiveRegistrar(archiveMapper, seqMapper, docFileMapper, templateMapper);
        when(archiveMapper.selectList(any())).thenReturn(List.of());
        when(docFileMapper.selectById(10L)).thenReturn(file(10L, "开题报告-1210.pdf"));
    }

    @Test
    void 首次取号从000001开始() {
        when(templateMapper.selectById(18L)).thenReturn(template(18L, "开题报告", "CONTRACT"));
        when(seqMapper.selectForUpdate("DJ", 2026)).thenReturn(null);

        DocArchive archive = registrar.archive(10L, 18L, "EMP0001", true, "u1", "fp");

        verify(seqMapper).insertRow("DJ", 2026, 1);
        assertEquals("DJ-2026-000001", archive.getArchiveNo());
        assertEquals("DJ", archive.getCategory());
        assertEquals(10, archive.getRetentionYears());
        assertEquals(LocalDate.of(2036, 12, 9), archive.getDueDate());
        assertEquals(1, archive.getVerifyValid());
        assertEquals("开题报告 2026-12-09", archive.getTitle());
        verify(archiveMapper).insert(any(DocArchive.class));
    }

    @Test
    void 已有序号时递增() {
        when(templateMapper.selectById(18L)).thenReturn(template(18L, "开题报告", "CONTRACT"));
        when(seqMapper.selectForUpdate("DJ", 2026)).thenReturn(41);

        DocArchive archive = registrar.archive(10L, 18L, "EMP0001", null, null, null);

        verify(seqMapper).updateNext("DJ", 2026, 42);
        assertEquals("DJ-2026-000042", archive.getArchiveNo());
        assertEquals(0, archive.getVerifyValid());
    }

    @Test
    void 同file_id重复登记不新增() {
        DocArchive exists = new DocArchive();
        exists.setId(1L);
        exists.setFileId(10L);
        exists.setArchiveNo("DJ-2026-000001");
        when(archiveMapper.selectList(any())).thenReturn(List.of(exists));

        DocArchive result = registrar.archive(10L, 18L, "EMP0001", true, "u1", "fp");

        assertEquals("DJ-2026-000001", result.getArchiveNo());
        verify(archiveMapper, never()).insert(any(DocArchive.class));
        verify(seqMapper, never()).selectForUpdate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void 公文类别取30年和GW号() {
        when(docFileMapper.selectById(10L)).thenReturn(file(10L, "通知.pdf"));
        when(templateMapper.selectById(7L)).thenReturn(template(7L, "公司通知", "GW"));
        when(seqMapper.selectForUpdate("GW", 2026)).thenReturn(null);

        DocArchive archive = registrar.archive(10L, 7L, "EMP0001", null, null, null);

        assertEquals("GW-2026-000001", archive.getArchiveNo());
        assertEquals(30, archive.getRetentionYears());
        assertEquals(LocalDate.of(2056, 12, 9), archive.getDueDate());
    }

    @Test
    void 未知doc_type归单证_无模板用文件名作题名() {
        when(seqMapper.selectForUpdate("DJ", 2026)).thenReturn(null);

        DocArchive archive = registrar.archive(10L, null, "u1", null, null, null);

        assertEquals("DJ", archive.getCategory());
        assertEquals("开题报告-1210 2026-12-09", archive.getTitle());
        assertNull(archive.getTemplateCode());
        assertEquals(10, archive.getRetentionYears());
    }

    @Test
    void 文件不存在时报错() {
        when(docFileMapper.selectById(99L)).thenReturn(null);

        org.junit.jupiter.api.Assertions.assertThrows(
                com.example.oa.common.exception.BusinessException.class,
                () -> registrar.archive(99L, null, "u1", null, null, null));
    }

    private static DocFile file(Long id, String name) {
        DocFile file = new DocFile();
        file.setId(id);
        file.setFileName(name);
        file.setMime("application/pdf");
        file.setCreatedAt(LocalDateTime.of(2026, 12, 9, 18, 0));
        return file;
    }

    private static DocTemplate template(Long id, String name, String docType) {
        DocTemplate template = new DocTemplate();
        template.setId(id);
        template.setCode("TPL-" + id);
        template.setName(name);
        template.setDocType(docType);
        return template;
    }
}
