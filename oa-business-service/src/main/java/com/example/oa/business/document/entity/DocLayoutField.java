package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 模板字段绑定。
 * <p>
 * 两种模式：{@code CELL} 写入表格单元格（版式由 Word 保证，优先用这个）；
 * {@code BOX} 在 PDF 指定百分比位置绘制（用于非表格的空白处）。
 * 两种模式共用同一套抽取结果，按 {@code field_key} 关联。
 */
@TableName("doc_layout_field")
@Data
public class DocLayoutField {

    public static final String BIND_CELL = "CELL";
    public static final String BIND_BOX = "BOX";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long templateId;
    private String fieldKey;
    private String label;
    private String bindType;

    /** CELL：表序号 / 逻辑行 / 逻辑起始列 */
    private Integer t;
    private Integer r;
    private Integer c;

    /** BOX：百分比坐标 */
    private Integer page;
    // Lombok 的 getXPct/setXPct 会被 Jackson 识别成 "XPct"，这里显式绑定 JSON 名，避免前端传 xPct 时丢值
    @JsonProperty("xPct")
    private BigDecimal xPct;
    @JsonProperty("yPct")
    private BigDecimal yPct;
    @JsonProperty("wPct")
    private BigDecimal wPct;
    @JsonProperty("hPct")
    private BigDecimal hPct;

    private String prefixText;
    private String suffixText;

    private String fontFamily;
    private BigDecimal fontSize;
    private Integer bold;
    private String align;
    private String color;

    private Integer sortNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

