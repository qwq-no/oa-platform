package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 英文键建议请求（跨服务契约，business 与 ai 共用）。
 * <p>
 * 一次批量最多 {@code 50} 个标签：识别层把"字典没命中"的中文标签攒起来发一次，
 * 不逐标签调用（成本与延迟都在调用次数上）。
 */
@Data
public class SuggestKeysRequest {

    /** 待生成英文键的中文标签 */
    private List<String> labels = new ArrayList<>();

    /** 已经存在的字段键，用来避免模型生成重复键 */
    private List<String> existingKeys = new ArrayList<>();
}
