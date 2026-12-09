package com.example.oa.business.document.dto;

import lombok.Data;

/**
 * 档案补登记入参（B64）：加时间窗，避免把历史 e2e 产物当档案扫进来。
 * <p>
 * {@code dryRun=true} 时只返回候选清单，不写库。
 */
@Data
public class ArchiveRebuildRequest {

    /** 只补 created_at >= now()-N 天的文件；默认 30，上限 365。 */
    private Integer sinceDays;

    /** 只补某模板（当前文件表没有 template_id 关联，传非空会报错）。 */
    private Long templateId;

    /** true = 只返回将归档的清单，不写库。 */
    private Boolean dryRun;
}
