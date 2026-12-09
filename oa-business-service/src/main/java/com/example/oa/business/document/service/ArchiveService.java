package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.entity.DocArchive;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.event.DocumentGeneratedEvent;
import com.example.oa.business.document.mapper.DocArchiveMapper;
import com.example.oa.business.document.mapper.DocFileMapper;
import com.example.oa.business.document.vo.ArchiveVO;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 档案台账（B63）：列表/详情/撤销/统计、到期扫描、补登记。
 * <p>
 * 登记本身在 {@link ArchiveRegistrar}（独立短事务）；这里只做查询与运维动作。
 * 到期提醒靠 {@code notified_at} 幂等——发过就不再发，重跑返回 {@code notified=0}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArchiveService {

    private static final int PAGE_DEFAULT = 20;
    private static final int PAGE_MAX = 100;
    private static final int DUE_DAYS_DEFAULT = 90;
    private static final int DUE_DAYS_MAX = 3650;

    private final DocArchiveMapper archiveMapper;
    private final DocFileMapper docFileMapper;
    private final ArchiveRegistrar registrar;
    private final NotificationService notificationService;
    private final EmployeeFeignClient employeeFeignClient;

    /** 事件消费入口：幂等登记，重复事件不会新增行。 */
    public DocArchive archiveGenerated(DocumentGeneratedEvent event) {
        return registrar.archive(event.fileId(), event.templateId(), event.generatedBy(),
                event.verifyValid(), event.signerId(), event.certFingerprint());
    }

    public IPage<ArchiveVO> list(String keyword, String category, Integer year, String status,
                                 int page, int size) {
        int current = Math.max(page, 1);
        int pageSize = size <= 0 ? PAGE_DEFAULT : Math.min(size, PAGE_MAX);

        QueryWrapper<DocArchive> query = new QueryWrapper<>();
        String state = (status == null || status.isBlank()) ? DocArchive.STATUS_ARCHIVED : status;
        query.eq("status", state);
        if (category != null && !category.isBlank()) {
            query.eq("category", category.trim().toUpperCase());
        }
        if (year != null) {
            LocalDateTime from = LocalDate.of(year, 1, 1).atStartOfDay();
            query.ge("created_at", from).lt("created_at", from.plusYears(1));
        }
        String kw = keyword == null ? null : keyword.trim();
        if (kw != null && !kw.isEmpty()) {
            query.and(w -> w.like("title", kw).or().like("archive_no", kw));
        }
        query.orderByDesc("created_at").orderByDesc("id");

        Page<DocArchive> result = archiveMapper.selectPage(new Page<>(current, pageSize), query);
        Map<Long, DocFile> files = loadFiles(result.getRecords());

        Page<ArchiveVO> voPage = new Page<>(result.getCurrent(), result.getSize(), result.getTotal());
        voPage.setRecords(result.getRecords().stream()
                .map(a -> ArchiveVO.of(a, files.get(a.getFileId())))
                .collect(Collectors.toList()));
        return voPage;
    }

    public ArchiveVO detail(Long id) {
        DocArchive archive = require(id);
        return ArchiveVO.of(archive, docFileMapper.selectById(archive.getFileId()));
    }

    /** 下载用：先按档案 id 找文件，再由文件服务判存在。 */
    public DocFile fileOf(Long archiveId) {
        DocArchive archive = require(archiveId);
        DocFile file = docFileMapper.selectById(archive.getFileId());
        if (file == null || (file.getDeleted() != null && file.getDeleted() == 1)) {
            throw new BusinessException("档案原件不存在或已删除");
        }
        return file;
    }

    /** 撤销归档：只改状态，不删台账（档案要留痕）。备注必填。 */
    @Transactional
    public void voidArchive(Long id, String remark) {
        DocArchive archive = require(id);
        if (DocArchive.STATUS_VOID.equals(archive.getStatus())) {
            throw new BusinessException("该档案已撤销");
        }
        if (!DocArchive.STATUS_ARCHIVED.equals(archive.getStatus())) {
            throw new BusinessException("当前状态不可撤销：" + archive.getStatus());
        }
        String reason = remark == null ? "" : remark.trim();
        if (reason.isEmpty()) {
            throw new BusinessException("撤销归档必须填写备注");
        }
        archiveMapper.updateStatus(id, DocArchive.STATUS_VOID, truncate(reason, 200), LocalDateTime.now());
        log.info("档案撤销: id={}, archiveNo={}, reason={}", id, archive.getArchiveNo(), reason);
    }

    public Map<String, Object> stats() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("total", archiveMapper.selectCount(
                new QueryWrapper<DocArchive>().eq("status", DocArchive.STATUS_ARCHIVED)));
        body.put("byCategory", archiveMapper.countByCategory());
        body.put("byYear", archiveMapper.countByYear());
        body.put("byTemplate", archiveMapper.countByTemplate());
        return body;
    }

    /**
     * 到期扫描：找 90 天内到期的已归档档案，按生成人发定向通知，发完回填 {@code notified_at}。
     * 收件人查不到账号（或发送失败）计入 {@code skipped}，下次还能重试。
     */
    public Map<String, Object> scanDue(Integer days) {
        int window = days == null || days <= 0 ? DUE_DAYS_DEFAULT : Math.min(days, DUE_DAYS_MAX);
        LocalDate limit = LocalDate.now().plusDays(window);
        List<DocArchive> rows = archiveMapper.selectDue(limit);

        int notified = 0;
        int skipped = 0;
        String publisherId = UserContext.getUserId() == null ? "system" : UserContext.getUserId();
        for (DocArchive archive : rows) {
            String userId = resolveUserId(archive.getGeneratedBy());
            if (userId == null || userId.isBlank()) {
                skipped++;
                log.warn("档案到期提醒跳过：找不到生成人账号 archiveNo={}, generatedBy={}",
                        archive.getArchiveNo(), archive.getGeneratedBy());
                continue;
            }
            try {
                notificationService.publish(publisherId, dueNotification(archive, userId));
                archiveMapper.markNotified(archive.getId(), LocalDateTime.now());
                notified++;
            } catch (Exception e) {
                skipped++;
                log.warn("档案到期提醒发送失败 archiveNo={}: {}", archive.getArchiveNo(), e.getMessage());
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scanned", rows.size());
        body.put("notified", notified);
        body.put("skipped", skipped);
        body.put("windowDays", window);
        body.put("limit", limit.toString());
        return body;
    }

    /**
     * 补登记：扫 {@code doc_file} 里「已生成但未归档」的 PDF。
     * <p>
     * 判定口径（报告里也写了）：{@code mime=application/pdf}、{@code file_path} 含 {@code generated/}、
     * 未删除、且 {@code id} 不在 {@code doc_archive.file_id} 里。补登记拿不到模板，模板字段留空、
     * 类别按 DJ、题名用文件名。
     */
    public Map<String, Object> rebuild() {
        List<DocFile> files = docFileMapper.selectList(new QueryWrapper<DocFile>()
                .eq("deleted", 0)
                .eq("mime", "application/pdf")
                .like("file_path", "generated/")
                .notInSql("id", "SELECT file_id FROM doc_archive"));

        int archived = 0;
        int failed = 0;
        for (DocFile file : files) {
            try {
                registrar.archive(file.getId(), null, file.getUploaderId(), null, null, null);
                archived++;
            } catch (Exception e) {
                failed++;
                log.warn("补登记失败 fileId={}: {}", file.getId(), e.getMessage());
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scanned", files.size());
        body.put("archived", archived);
        body.put("failed", failed);
        return body;
    }

    private DocArchive require(Long id) {
        DocArchive archive = id == null ? null : archiveMapper.selectById(id);
        if (archive == null) {
            throw new BusinessException("档案不存在");
        }
        return archive;
    }

    private Map<Long, DocFile> loadFiles(List<DocArchive> archives) {
        List<Long> ids = archives.stream()
                .map(DocArchive::getFileId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<DocFile> files = docFileMapper.selectBatchIds(ids);
        return files.stream().collect(Collectors.toMap(DocFile::getId, Function.identity(), (a, b) -> a));
    }

    private NotificationPublishDTO dueNotification(DocArchive archive, String userId) {
        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle("档案 " + archive.getArchiveNo() + " 将在 " + archive.getDueDate() + " 到期");
        dto.setContent(String.format("档案《%s》（%s）保管期至 %s，请按规定办理后续处置。",
                archive.getTitle(), archive.getArchiveNo(), archive.getDueDate()));
        dto.setType("archive_due");
        dto.setTargetType("specific");
        dto.setTargetMode("subordinates");
        dto.setTargetUserIds(List.of(userId));
        dto.setTargetInfo("档案到期提醒");
        return dto;
    }

    private String resolveUserId(String employeeNo) {
        if (employeeNo == null || employeeNo.isBlank()) {
            return null;
        }
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeNo);
            if (r == null || r.getData() == null) {
                return null;
            }
            return r.getData().getUserId();
        } catch (Exception e) {
            log.warn("查生成人账号失败 employeeNo={}: {}", employeeNo, e.getMessage());
            return null;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
