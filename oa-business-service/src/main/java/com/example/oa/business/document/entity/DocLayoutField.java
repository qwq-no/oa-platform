package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 模板字段绑定。
 * <p>
 * 三种模式：{@code CELL} 写入表格单元格、{@code TEXT} 替换正文段落里的字符区间、
 * {@code BOX} 在 PDF 指定百分比位置绘制。前两种由 Word 负责排版，优先用；
 * BOX 只用于确实没有结构化落点的自由版式。
 * 三种模式共用同一套抽取结果，按 {@code field_key} 关联。
 */
@TableName("doc_layout_field")
@Data
public class DocLayoutField {

    public static final String BIND_CELL = "CELL";
    public static final String BIND_TEXT = "TEXT";
    public static final String BIND_BOX = "BOX";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long templateId;
    private String fieldKey;
    private String label;
    private String bindType;

    /** CELL：表序号 / 逻辑行 / 逻辑起始列；TEXT：r=正文段落序号，t=-1 */
    private Integer t;
    private Integer r;
    private Integer c;

    /** TEXT：段落内的字符起点与长度（相对 p.getText()） */
    private Integer charStart;
    private Integer charLen;

    /** BOX：值区域最多容纳几行；1 就是一条红线 */
    private Integer lineRows;

    /** BOX：百分比坐标 */
    private Integer page;
    // Lombok 的 getXPct 会让 Jackson 推断出 xpct，与 xPct 形成重复键；
    // 字段名改成 posX 系列，再用 @JsonProperty 固定对外 JSON 名与数据库列名。
    @JsonProperty("xPct")
    @TableField("x_pct")
    private BigDecimal posX;
    @JsonProperty("yPct")
    @TableField("y_pct")
    private BigDecimal posY;
    @JsonProperty("wPct")
    @TableField("w_pct")
    private BigDecimal posW;
    @JsonProperty("hPct")
    @TableField("h_pct")
    private BigDecimal posH;

    /** 兼容旧字段，新逻辑不再使用 */
    private String prefixText;
    private String suffixText;

    /** 内容模板：如 "¥${amount} 元"；不含占位时整段作为常量输出 */
    private String contentTemplate;

    private String fontFamily;
    private BigDecimal fontSize;
    private Integer bold;
    private String align;
    private String color;

    private Integer sortNo;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * 是否命中字段字典。识别层的瞬时结果，只用于前端标注，不入库。
     * <p>
     * 未命中时 {@code fieldKey} 留空、中文标签原样带出，等后续用模型生成英文键。
     */
    @TableField(exist = false)
    private Boolean dictMatched;

    /**
     * 字段键是否来自模型建议（B23）。识别层的瞬时结果，同 {@code dictMatched} 不入库。
     * <p>
     * 只给建议、不自动写字典：用户在设置页确认后才落库（下一批做界面）。
     */
    @TableField(exist = false)
    private Boolean aiSuggested;
}



