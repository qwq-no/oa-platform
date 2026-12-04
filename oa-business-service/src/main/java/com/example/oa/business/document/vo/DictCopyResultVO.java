package com.example.oa.business.document.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 从源模板复制字典的结果（B25）。
 * <p>
 * 逐条确认，所以要有明确的三种去向：新插入（copied）、并入同名字段（merged）、
 * 因字段名对不上或键冲突而跳过（skipped）。前端据此提示"复制了几条、丢了几条"。
 */
@Data
public class DictCopyResultVO {

    private Long targetTemplateId;
    private Long sourceTemplateId;

    /** 新插入目标模板的行数 */
    private int copied;
    /** 并入目标模板已有字段（同名字段只补别名）的行数 */
    private int merged;
    /** 未命中目标模板字段名 / 键冲突而跳过的行数 */
    private int skipped;

    private List<Long> copiedIds = new ArrayList<>();
    private List<Long> skippedIds = new ArrayList<>();
}
