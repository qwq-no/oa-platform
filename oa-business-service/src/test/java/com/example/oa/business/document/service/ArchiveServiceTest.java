package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.document.entity.DocArchive;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.mapper.DocArchiveMapper;
import com.example.oa.business.document.mapper.DocFileMapper;
import com.example.oa.business.document.vo.ArchiveVO;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B63 台账：扫描幂等、收件人缺失跳过、撤销状态机、列表脱敏、补登记失败不毒整批。 */
class ArchiveServiceTest {

    private DocArchiveMapper archiveMapper;
    private DocFileMapper docFileMapper;
    private ArchiveRegistrar registrar;
    private NotificationService notificationService;
    private EmployeeFeignClient employeeFeignClient;
    private ArchiveService service;

    @BeforeEach
    void setUp() {
        archiveMapper = mock(DocArchiveMapper.class);
        docFileMapper = mock(DocFileMapper.class);
        registrar = mock(ArchiveRegistrar.class);
        notificationService = mock(NotificationService.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        service = new ArchiveService(archiveMapper, docFileMapper, registrar,
                notificationService, employeeFeignClient);
    }

    @Test
    void 到期扫描发通知并回填notified_at() {
        when(archiveMapper.selectDue(any(LocalDate.class))).thenReturn(List.of(archive(1L, "EMP0001")));
        when(employeeFeignClient.getById("EMP0001")).thenReturn(Result.success(employee("u1")));

        Map<String, Object> r = service.scanDue(90);

        assertEquals(1, r.get("scanned"));
        assertEquals(1, r.get("notified"));
        assertEquals(0, r.get("skipped"));
        verify(archiveMapper).markNotified(eq(1L), any(LocalDateTime.class));
        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(anyString(), captor.capture());
        assertEquals("archive_due", captor.getValue().getType());
        assertTrue(captor.getValue().getTitle().contains("DJ-2026-000001"));
    }

    @Test
    void 找不到收件人时计skipped且不标记已提醒() {
        when(archiveMapper.selectDue(any(LocalDate.class))).thenReturn(List.of(archive(2L, null)));

        Map<String, Object> r = service.scanDue(null);

        assertEquals(1, r.get("scanned"));
        assertEquals(0, r.get("notified"));
        assertEquals(1, r.get("skipped"));
        verify(notificationService, never()).publish(anyString(), any());
        verify(archiveMapper, never()).markNotified(any(), any());
    }

    @Test
    void 撤销归档只改状态() {
        when(archiveMapper.selectById(5L)).thenReturn(archive(5L, "EMP0001"));

        service.voidArchive(5L, " 重复归档 ");

        verify(archiveMapper).updateStatus(eq(5L), eq(DocArchive.STATUS_VOID), eq("重复归档"),
                any(LocalDateTime.class));
    }

    @Test
    void 已撤销的档案再撤回报错() {
        DocArchive voided = archive(6L, "EMP0001");
        voided.setStatus(DocArchive.STATUS_VOID);
        when(archiveMapper.selectById(6L)).thenReturn(voided);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.voidArchive(6L, "再撤一次"));
        assertEquals("该档案已撤销", e.getMsg());
    }

    @Test
    void 撤销备注必填() {
        when(archiveMapper.selectById(7L)).thenReturn(archive(7L, "EMP0001"));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.voidArchive(7L, "  "));
        assertEquals("撤销归档必须填写备注", e.getMsg());
    }

    @Test
    void 列表默认只查已归档且分页上限100() {
        DocArchive row = archive(8L, "EMP0001");
        Page<DocArchive> page = new Page<>(1, 100, 1);
        page.setRecords(List.of(row));
        when(archiveMapper.selectPage(any(), any())).thenReturn(page);

        DocFile file = new DocFile();
        file.setId(100L);
        file.setFileName("开题报告.pdf");
        file.setMime("application/pdf");
        file.setSizeBytes(1024L);
        when(docFileMapper.selectBatchIds(any())).thenReturn(List.of(file));

        IPage<ArchiveVO> result = service.list("开题", "DJ", 2026, null, 1, 500);

        assertEquals(1, result.getRecords().size());
        assertEquals("开题报告.pdf", result.getRecords().get(0).getFileName());
        assertEquals(100, result.getSize());
        assertEquals("/api/document/archive/8/download", result.getRecords().get(0).getDownloadUrl());
        ArgumentCaptor<Page<DocArchive>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(archiveMapper).selectPage(pageCaptor.capture(), any());
        assertEquals(100, pageCaptor.getValue().getSize());
    }

    @Test
    void 补登记单个失败不影响其余() {
        DocFile ok = new DocFile();
        ok.setId(11L);
        DocFile bad = new DocFile();
        bad.setId(12L);
        when(docFileMapper.selectList(any())).thenReturn(List.of(ok, bad));
        when(registrar.archive(eq(11L), any(), any(), any(), any(), any()))
                .thenReturn(archive(11L, "EMP0001"));
        when(registrar.archive(eq(12L), any(), any(), any(), any(), any()))
                .thenThrow(new BusinessException("坏了"));

        Map<String, Object> r = service.rebuild();

        assertEquals(2, r.get("scanned"));
        assertEquals(1, r.get("archived"));
        assertEquals(1, r.get("failed"));
    }

    private static DocArchive archive(Long id, String generatedBy) {
        DocArchive archive = new DocArchive();
        archive.setId(id);
        archive.setArchiveNo("DJ-2026-000001");
        archive.setFileId(100L);
        archive.setTitle("开题报告 2026-12-09");
        archive.setCategory("DJ");
        archive.setStatus(DocArchive.STATUS_ARCHIVED);
        archive.setGeneratedBy(generatedBy);
        archive.setVerifyValid(0);
        archive.setRetentionYears(10);
        archive.setDueDate(LocalDate.now().plusDays(30));
        archive.setCreatedAt(LocalDateTime.now());
        return archive;
    }

    private static EmployeeInternalDTO employee(String userId) {
        EmployeeInternalDTO dto = new EmployeeInternalDTO();
        dto.setUserId(userId);
        return dto;
    }
}
