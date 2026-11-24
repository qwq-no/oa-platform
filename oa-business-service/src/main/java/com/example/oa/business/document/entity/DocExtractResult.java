package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 抽取结果。每行对应一个字段：命中则带 quote 与位置，未命中则 {@code status=UNRECOGNIZED}。
 * <p>
 * 结构约束：同一任务下"命中行 ∪ UNRECOGNIZED 行"必须等于字段名录，不能有缺失。
 */
@TableName("doc_extract_result")
@Data
public class DocExtractResult {

    public static final String MATCHED = "MATCHED";
    public static final String UNRECOGNIZED = "UNRECOGNIZED";
    public static final String REJECTED = "REJECTED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;
    private String fieldKey;
    private String quote;
    private Integer page;
    /** 表序号 */
    private Integer t;
    private Integer r;
    private Integer c;
    private Integer span;
    private Integer rowSpan;
    private BigDecimal confidence;
    private String status;
    private String rejectReason;
    private String extractorVersion;
    private String extractionMode;
    private String textHash;
    private LocalDateTime createdAt;
}
