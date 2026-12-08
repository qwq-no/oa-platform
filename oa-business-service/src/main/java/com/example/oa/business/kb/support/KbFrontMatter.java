package com.example.oa.business.kb.support;

import java.time.LocalDate;

/**
 * 语料 front-matter 的已解析结果（缺席一律为 {@code null}，判定交给调用方）。
 *
 * @param title        标题；缺席时要回退到正文首个 H1
 * @param category     类别：制度 / 系统说明；缺席时回退到所在目录名
 * @param effectiveDate 生效日期
 * @param version      版本，缺省 {@code v1}
 * @param deptScope    可见部门范围，空串 = 全员
 * @param roleScope    可见角色范围，空串 = 全员
 */
public record KbFrontMatter(String title,
                            String category,
                            LocalDate effectiveDate,
                            String version,
                            String deptScope,
                            String roleScope) {
}
