package com.example.oa.business.document.extract.model;

import lombok.Data;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 一个待抽取字段的定义。
 * <p>
 * 运行时的字段集来自模板占位符；这里只是它的抽取视角——标签、别名、可选的兜底正则。
 */
@Data
public class FieldSpec {

    private String key;
    /** 主标签 + 同义词，如 合同编号 / 合同号 / 单号 */
    private Set<String> labels = new LinkedHashSet<>();
    /** 无标签可依时的兜底正则；有分组取第 1 组 */
    private Pattern regex;
    private boolean required;

    public FieldSpec(String key, Set<String> labels) {
        this.key = key;
        this.labels = labels;
    }

    public FieldSpec(String key, Set<String> labels, Pattern regex) {
        this.key = key;
        this.labels = labels;
        this.regex = regex;
    }
}
