package com.example.oa.business.kb.dto;

import lombok.Data;

/**
 * 检索入参：{@code topK} 缺省 10，上限 50（再大对 120 字摘要没意义，也浪费上下文）。
 * <p>
 * {@code mode} 是 B49 加的：{@code bm25} / {@code vector} / {@code hybrid}，
 * 缺省走 {@code kb.retrieval.mode}（默认 hybrid）。消融脚本靠它一条命令跑四组，
 * 不用重启服务改配置。
 */
@Data
public class KbSearchRequest {

    private String query;
    private Integer topK;
    private String mode;
}
