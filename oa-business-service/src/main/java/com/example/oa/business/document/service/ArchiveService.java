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
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
    /** 补登记默认时间窗：只补近 30 天，历史 e2e 产物不再被扫。 */
    private static final int REBUILD_DAYS_DEFAULT = 30;
    private static final int REBUILD_DAYS_MAX = 365;
    /** 生成人解析不到时的兜底角色（{@code sys_role.code}）。 */
    private static final String FALLBACK_ROLE = "admin";
    /** {@code generated_by} 的系统占位值：无可显示的人名（页面显示「系统」）。 */
    private static final String SYSTEM_GENERATED_BY = "system";
    /**
     * 「来源过滤」（B64）：只有走过 {@code /document/generate} 的文件才有 {@code document.generated}
     * 事件。e2e 的 render/stamp/sign 产物同样落在 {@code generated/}，但没有事件——rebuild 不该把它们
     * 当档案扫进来。仅靠时间窗挡不住：e2e 天天跑，产物一直在窗口内。
     */
    private static final String GENERATED_EVENT_FILES =
            "SELECT CAST(JSON_UNQUOTE(JSON_EXTRACT(payload, '$.fileId')) AS UNSIGNED) "
                    + "FROM domain_event WHERE event_type = 'document.generated'";

    private final DocArchiveMapper archiveMapper;
    private final DocFileMapper docFileMapper;
    private final ArchiveRegistrar registrar;
    private final NotificationService notificationService;
    private final EmployeeFeignClient employeeFeignClient;
    private final FileStorageService fileStorageService;
    private final PeopleDirectory directory;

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
        fillGeneratedByNames(voPage.getRecords());
        return voPage;
    }

    public ArchiveVO detail(Long id) {
        DocArchive archive = require(id);
        ArchiveVO vo = ArchiveVO.of(archive, docFileMapper.selectById(archive.getFileId()));
        fillGeneratedByNames(List.of(vo));
        return vo;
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
     * 到期扫描：找窗口内到期的已归档档案，按生成人发定向通知，发完回填 {@code notified_at}。
     * <p>
     * 收件人兜底（B64）：生成人解析不到账号（空 / {@code system} / 账号已不存在）时转给
     * {@code admin} 角色成员，返回体单列 {@code fallback}；连管理员都查不到才进
     * {@code unresolved}。发送失败（含兜底失败）计入 {@code skipped}，下次还能重试。
     */
    public Map<String, Object> scanDue(Integer days) {
        return scanDue(days, null);
    }

    /**
     * 到期扫描（可指定发布人）：{@code publisherId} 为空时沿用「登录态 / system」口径；
     * 定时任务传 admin 成员 id，避免前端查不到发布人姓名（B65）。
     */
    public Map<String, Object> scanDue(Integer days, String publisherId) {
        int window = days == null || days <= 0 ? DUE_DAYS_DEFAULT : Math.min(days, DUE_DAYS_MAX);
        LocalDate limit = LocalDate.now().plusDays(window);
        List<DocArchive> rows = archiveMapper.selectDue(limit);

        int notified = 0;
        int skipped = 0;
        int fallback = 0;
        List<String> unresolved = new ArrayList<>();
        List<String> adminIds = null;
        String publisher = publisherId == null || publisherId.isBlank()
                ? (UserContext.getUserId() == null ? "system" : UserContext.getUserId())
                : publisherId;
        for (DocArchive archive : rows) {
            String userId = resolveUserId(archive.getGeneratedBy());
            boolean fallbackUsed = userId == null || userId.isBlank();
            List<String> receivers;
            if (!fallbackUsed) {
                receivers = List.of(userId);
            } else {
                if (adminIds == null) {
                    adminIds = adminUserIds();
                }
                if (adminIds.isEmpty()) {
                    unresolved.add(archive.getArchiveNo());
                    skipped++;
                    log.warn("档案到期提醒无收件人 archiveNo={}, generatedBy={}：生成人解析失败且无管理员账号",
                            archive.getArchiveNo(), archive.getGeneratedBy());
                    continue;
                }
                receivers = adminIds;
            }
            try {
                notificationService.publish(publisher, dueNotification(archive, receivers, fallbackUsed));
                archiveMapper.markNotified(archive.getId(), LocalDateTime.now());
                notified++;
                if (fallbackUsed) {
                    fallback++;
                }
            } catch (Exception e) {
                skipped++;
                log.warn("档案到期提醒发送失败 archiveNo={}: {}", archive.getArchiveNo(), e.getMessage());
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("scanned", rows.size());
        body.put("notified", notified);
        body.put("fallback", fallback);
        body.put("skipped", skipped);
        body.put("unresolved", unresolved);
        body.put("windowDays", window);
        body.put("limit", limit.toString());
        return body;
    }

    /**
     * 补登记：扫 {@code doc_file} 里「近 N 天生成、还没归档、且确实走过 /document/generate」的 PDF。
     * <p>
     * 判定口径：{@code mime=application/pdf}、{@code file_path} 含 {@code generated/}、
     * 未删除、{@code created_at >= now()-sinceDays}、{@code id} 在 {@code document.generated} 事件里、
     * 且不在 {@code doc_archive.file_id} 里。时间窗 + 来源（事件）双层过滤都是 B64 加的。
     * 补登记拿不到模板，模板字段留空、类别按 DJ、题名用文件名。
     * <p>
     * 磁盘上已经没有实体的行跳过（{@code missing}）：e2e 清理脚本只删文件不删 {@code doc_file} 行，
     * 若照登记会造出「有档案、无原件」的假档案。
     */
    public Map<String, Object> rebuild(Integer sinceDays, Boolean dryRun) {
        int days = sinceDays == null ? REBUILD_DAYS_DEFAULT : sinceDays;
        if (days <= 0) {
            throw new BusinessException("时间窗必须大于 0 天");
        }
        if (days > REBUILD_DAYS_MAX) {
            throw new BusinessException("时间窗过大，最多 365 天");
        }
        LocalDateTime from = LocalDateTime.now().minusDays(days);
        // 时间窗内、路径是生成目录的所有 PDF（含已归档、无事件的两类，用来报 skipped / noEvent）
        long skipped = docFileMapper.selectCount(windowQuery(from)
                .inSql("id", "SELECT file_id FROM doc_archive"));
        long noEvent = docFileMapper.selectCount(windowQuery(from)
                .notInSql("id", GENERATED_EVENT_FILES)
                .notInSql("id", "SELECT file_id FROM doc_archive"));
        List<DocFile> files = docFileMapper.selectList(windowQuery(from)
                .inSql("id", GENERATED_EVENT_FILES)
                .notInSql("id", "SELECT file_id FROM doc_archive")
                .orderByAsc("created_at"));

        boolean preview = Boolean.TRUE.equals(dryRun);
        int missing = 0;
        List<DocFile> present = new ArrayList<>();
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (DocFile file : files) {
            if (!existsOnDisk(file)) {
                missing++;
                log.warn("补登记跳过：原件已不在磁盘 fileId={}, path={}", file.getId(), file.getFilePath());
                continue;
            }
            present.add(file);
            candidates.add(candidate(file));
        }

        int archived = 0;
        int failed = 0;
        if (!preview) {
            for (DocFile file : present) {
                try {
                    registrar.archive(file.getId(), null, file.getUploaderId(), null, null, null);
                    archived++;
                } catch (Exception e) {
                    failed++;
                    log.warn("补登记失败 fileId={}: {}", file.getId(), e.getMessage());
                }
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("dryRun", preview);
        body.put("sinceDays", days);
        body.put("from", from.toString());
        body.put("scanned", files.size());
        body.put("skipped", skipped);
        body.put("noEvent", noEvent);
        body.put("missing", missing);
        body.put("candidates", candidates);
        body.put("archived", archived);
        body.put("failed", failed);
        return body;
    }

    /** rebuild 的公共过滤：未删除、PDF、落在 {@code generated/}、且创建时间在时间窗内。 */
    private static QueryWrapper<DocFile> windowQuery(LocalDateTime from) {
        return new QueryWrapper<DocFile>()
                .eq("deleted", 0)
                .eq("mime", "application/pdf")
                .like("file_path", "generated/")
                .ge("created_at", from);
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

    private NotificationPublishDTO dueNotification(DocArchive archive, List<String> receivers,
                                                   boolean fallback) {
        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle("档案 " + archive.getArchiveNo() + " 将在 " + archive.getDueDate() + " 到期");
        String body = String.format("档案《%s》（%s）保管期至 %s，请按规定办理后续处置。",
                archive.getTitle(), archive.getArchiveNo(), archive.getDueDate());
        if (fallback) {
            // 不把 generated_by 原值写进正文：那个值可能是解析不出的内部标识，没必要泄露给管理员
            body = body + "该档案原生成人账号已失效，请管理员接手处理。";
        }
        dto.setContent(body);
        dto.setType("archive_due");
        dto.setTargetType("specific");
        dto.setTargetMode("subordinates");
        dto.setTargetUserIds(receivers);
        dto.setTargetInfo(fallback ? "档案到期提醒（管理员兜底）" : "档案到期提醒");
        return dto;
    }

    /**
     * 回填生成人姓名（B80）：列表一次、详情一次，一页最多 2 条 SQL。
     * <p>
     * {@code generated_by} 的历史取值有三种：员工 id（{@code e1}）、工号（{@code EMP0001}）、
     * {@code system}。先按 id 批量查，没命中的再按工号批量查；{@code system} 与解析不到的值返回
     * {@code null}，由页面显示「系统」或原值。空集合不发查询。
     */
    private void fillGeneratedByNames(List<ArchiveVO> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<String> raw = new LinkedHashSet<>();
        for (ArchiveVO vo : records) {
            String value = trimToNull(vo.getGeneratedBy());
            if (value != null && !SYSTEM_GENERATED_BY.equalsIgnoreCase(value)) {
                raw.add(value);
            }
        }
        Map<String, String> byId = raw.isEmpty() ? Map.of() : directory.employeeNames(raw);
        Set<String> unresolved = raw.stream()
                .filter(v -> !byId.containsKey(v))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, String> byNo = unresolved.isEmpty() ? Map.of() : directory.employeeNamesByNo(unresolved);
        for (ArchiveVO vo : records) {
            String value = trimToNull(vo.getGeneratedBy());
            String name = null;
            if (value != null) {
                name = byId.get(value);
                if (name == null) {
                    name = byNo.get(value);
                }
            }
            vo.setGeneratedByName(name);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 兜底收件人：{@code admin} 角色成员的用户 ID；查不到返回空表（由调用方计入 unresolved）。 */
    private List<String> adminUserIds() {
        try {
            Result<List<String>> r = employeeFeignClient.getRoleUserIds(FALLBACK_ROLE);
            if (r == null || r.getData() == null) {
                return List.of();
            }
            return r.getData().stream()
                    .filter(id -> id != null && !id.isBlank())
                    .distinct()
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.warn("查管理员账号失败 role={}: {}", FALLBACK_ROLE, e.getMessage());
            return List.of();
        }
    }

    private static Map<String, Object> candidate(DocFile file) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("fileId", file.getId());
        item.put("fileName", file.getFileName());
        item.put("createdAt", file.getCreatedAt() == null ? null : file.getCreatedAt().toString());
        return item;
    }

    private boolean existsOnDisk(DocFile file) {
        try {
            Path path = fileStorageService.pathOf(file);
            return path != null && Files.exists(path);
        } catch (Exception e) {
            log.warn("补登记校验原件失败 fileId={}: {}", file.getId(), e.getMessage());
            return false;
        }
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
