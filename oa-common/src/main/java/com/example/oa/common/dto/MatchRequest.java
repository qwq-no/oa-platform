package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 语义配对请求（跨服务契约，放 common 供 business 与 ai 共用）。
 * <p>
 * 一次请求完成整篇文档的字段配对，避免逐个字段调用——成本与延迟都在调用次数上。
 */
@Data
public class MatchRequest {

    private List<FieldDef> fields = new ArrayList<>();
    private List<Candidate> candidates = new ArrayList<>();

    @Data
    public static class FieldDef {
        private String key;
        private String label;
        private List<String> synonyms = new ArrayList<>();
        private String valueType;
        private String sample;
    }

    @Data
    public static class Candidate {
        private int id;
        private String text;
    }
}
