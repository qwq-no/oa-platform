package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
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
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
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

    @TempDir
    Path tmp;

    private DocArchiveMapper archiveMapper;
    private DocFileMapper docFileMapper;
    private ArchiveRegistrar registrar;
    private NotificationService notificationService;
    private EmployeeFeignClient employeeFeignClient;
    private FileStorageService fileStorageService;
    private PeopleDirectory directory;
    private ArchiveService service;

    @BeforeEach
    void setUp() {
        archiveMapper = mock(DocArchiveMapper.class);
        docFileMapper = mock(DocFileMapper.class);
        registrar = mock(ArchiveRegistrar.class);
        notificationService = mock(NotificationService.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        fileStorageService = mock(FileStorageService.class);
        directory = mock(PeopleDirectory.class);
        service = new ArchiveService(archiveMapper, docFileMapper, registrar,
                notificationService, employeeFeignClient, fileStorageService, directory);
        when(docFileMapper.selectCount(any())).thenReturn(0L);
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
    void 找不到收件人时兜底也找不到管理员才计unresolved() {
        when(archiveMapper.selectDue(any(LocalDate.class))).thenReturn(List.of(archive(2L, null)));
        when(employeeFeignClient.getRoleUserIds("admin")).thenReturn(Result.success(List.of()));

        Map<String, Object> r = service.scanDue(null);

        assertEquals(1, r.get("scanned"));
        assertEquals(0, r.get("notified"));
        assertEquals(0, r.get("fallback"));
        assertEquals(1, r.get("skipped"));
        assertEquals(List.of("DJ-2026-000001"), r.get("unresolved"));
        verify(notificationService, never()).publish(anyString(), any());
        verify(archiveMapper, never()).markNotified(any(), any());
    }

    @Test
    void 到期扫描可指定发布人() {
        when(archiveMapper.selectDue(any(LocalDate.class))).thenReturn(List.of(archive(4L, "EMP0001")));
        when(employeeFeignClient.getById("EMP0001")).thenReturn(Result.success(employee("u1")));

        Map<String, Object> r = service.scanDue(90, "u9");

        assertEquals(1, r.get("notified"));
        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(eq("u9"), captor.capture());
        assertEquals(List.of("u1"), captor.getValue().getTargetUserIds());
    }

    @Test
    void 生成人无法解析时兜底发给管理员并回填notified_at() {
        when(archiveMapper.selectDue(any(LocalDate.class))).thenReturn(List.of(archive(3L, "system")));
        when(employeeFeignClient.getById("system")).thenReturn(null);
        when(employeeFeignClient.getRoleUserIds("admin")).thenReturn(Result.success(List.of("u1", "u9")));

        Map<String, Object> r = service.scanDue(90);

        assertEquals(1, r.get("notified"));
        assertEquals(1, r.get("fallback"));
        assertEquals(0, r.get("skipped"));
        assertEquals(List.of(), r.get("unresolved"));
        verify(archiveMapper).markNotified(eq(3L), any(LocalDateTime.class));
        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(anyString(), captor.capture());
        assertEquals(List.of("u1", "u9"), captor.getValue().getTargetUserIds());
        assertTrue(captor.getValue().getContent().contains("原生成人"));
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
    void 补登记单个失败不影响其余() throws Exception {
        DocFile ok = file(11L, "ok.pdf");
        DocFile bad = file(12L, "bad.pdf");
        when(docFileMapper.selectList(any())).thenReturn(List.of(ok, bad));
        stubOnDisk(ok);
        stubOnDisk(bad);
        when(registrar.archive(eq(11L), any(), any(), any(), any(), any()))
                .thenReturn(archive(11L, "EMP0001"));
        when(registrar.archive(eq(12L), any(), any(), any(), any(), any()))
                .thenThrow(new BusinessException("坏了"));

        Map<String, Object> r = service.rebuild(30, false);

        assertEquals(2, r.get("scanned"));
        assertEquals(1, r.get("archived"));
        assertEquals(1, r.get("failed"));
        assertEquals(2, ((List<?>) r.get("candidates")).size());
    }

    @Test
    void 补登记dryRun只返回候选不写库() throws Exception {
        DocFile a = file(21L, "a.pdf");
        DocFile b = file(22L, "b.pdf");
        when(docFileMapper.selectList(any())).thenReturn(List.of(a, b));
        stubOnDisk(a);
        stubOnDisk(b);

        Map<String, Object> r = service.rebuild(30, true);

        assertEquals(true, r.get("dryRun"));
        assertEquals(2, ((List<?>) r.get("candidates")).size());
        assertEquals(0, r.get("archived"));
        assertEquals(0L, r.get("skipped"));
        assertEquals(0L, r.get("noEvent"));
        assertEquals(30, r.get("sinceDays"));
        verify(registrar, never()).archive(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 补登记只扫有生成事件的文件() {
        when(docFileMapper.selectList(any())).thenReturn(List.of());

        service.rebuild(30, true);

        ArgumentCaptor<QueryWrapper<DocFile>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(docFileMapper).selectList(captor.capture());
        assertTrue(captor.getValue().getCustomSqlSegment().contains("document.generated"),
                "rebuild 必须按 document.generated 事件做来源过滤");
    }

    @Test
    void 补登记时间窗超上限报错() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.rebuild(400, false));
        assertEquals("时间窗过大，最多 365 天", e.getMsg());
        verify(docFileMapper, never()).selectList(any());
    }

    @Test
    void 补登记不传时间窗时默认30天() {
        when(docFileMapper.selectList(any())).thenReturn(List.of());

        Map<String, Object> r = service.rebuild(null, true);

        assertEquals(30, r.get("sinceDays"));
        assertEquals(true, r.get("dryRun"));
        assertEquals(0, ((List<?>) r.get("candidates")).size());
    }

    @Test
    void 补登记原件不在磁盘的行计入missing且不登记() throws Exception {
        DocFile present = file(31L, "still-here.pdf");
        DocFile gone = file(32L, "gone.pdf");
        when(docFileMapper.selectList(any())).thenReturn(List.of(present, gone));
        stubOnDisk(present);
        when(fileStorageService.pathOf(gone)).thenReturn(tmp.resolve("gone.pdf"));

        Map<String, Object> r = service.rebuild(30, false);

        assertEquals(2, r.get("scanned"));
        assertEquals(1, r.get("missing"));
        assertEquals(1, r.get("archived"));
        verify(registrar, never()).archive(eq(32L), any(), any(), any(), any(), any());
    }

    // ---------- 展示姓名（B80） ----------

    @Test
    void 列表回填生成人姓名_system为null且只发一条查询() {
        DocArchive named = archive(41L, "e1");
        DocArchive system = archive(42L, "system");
        Page<DocArchive> page = new Page<>(1, 20, 2);
        page.setRecords(List.of(named, system));
        when(archiveMapper.selectPage(any(), any())).thenReturn(page);
        when(docFileMapper.selectBatchIds(any())).thenReturn(List.of());
        when(directory.employeeNames(any())).thenReturn(Map.of("e1", "王子涵"));

        IPage<ArchiveVO> result = service.list(null, null, null, null, 1, 20);

        assertEquals("王子涵", result.getRecords().get(0).getGeneratedByName());
        assertEquals(null, result.getRecords().get(1).getGeneratedByName(), "system 解析不到姓名，返回 null");
        ArgumentCaptor<Collection<String>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(directory).employeeNames(ids.capture());
        assertTrue(ids.getValue().contains("e1"));
        assertTrue(ids.getValue().stream().noneMatch("system"::equalsIgnoreCase),
                "system 不该进查询");
        verify(directory, never()).employeeNamesByNo(any());
    }

    @Test
    void 生成人id查不到时按工号兜底() {
        DocArchive legacy = archive(43L, "EMP0001");
        Page<DocArchive> page = new Page<>(1, 20, 1);
        page.setRecords(List.of(legacy));
        when(archiveMapper.selectPage(any(), any())).thenReturn(page);
        when(docFileMapper.selectBatchIds(any())).thenReturn(List.of());
        when(directory.employeeNames(any())).thenReturn(Map.of());
        when(directory.employeeNamesByNo(any())).thenReturn(Map.of("EMP0001", "陈雅琴"));

        IPage<ArchiveVO> result = service.list(null, null, null, null, 1, 20);

        assertEquals("陈雅琴", result.getRecords().get(0).getGeneratedByName());
    }

    @Test
    void 详情回填生成人姓名() {
        when(archiveMapper.selectById(44L)).thenReturn(archive(44L, "e1"));
        when(directory.employeeNames(any())).thenReturn(Map.of("e1", "王子涵"));

        ArchiveVO vo = service.detail(44L);

        assertEquals("王子涵", vo.getGeneratedByName());
    }

    @Test
    void 生成人解析不到时返回null() {
        when(archiveMapper.selectById(45L)).thenReturn(archive(45L, "nobody"));
        when(directory.employeeNames(any())).thenReturn(Map.of());
        when(directory.employeeNamesByNo(any())).thenReturn(Map.of());

        ArchiveVO vo = service.detail(45L);

        assertEquals(null, vo.getGeneratedByName(), "解析不到就是 null，不回落成原始 id");
        assertEquals("nobody", vo.getGeneratedBy(), "原始值仍然保留，页面可选择显示");
    }

    private DocFile file(Long id, String name) {
        DocFile f = new DocFile();
        f.setId(id);
        f.setFileName(name);
        f.setFilePath("generated/20261209/" + name);
        f.setMime("application/pdf");
        f.setCreatedAt(LocalDateTime.now().minusDays(1));
        return f;
    }

    private void stubOnDisk(DocFile f) throws IOException {
        Path p = tmp.resolve(f.getFileName());
        Files.write(p, new byte[]{1});
        when(fileStorageService.pathOf(f)).thenReturn(p);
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

