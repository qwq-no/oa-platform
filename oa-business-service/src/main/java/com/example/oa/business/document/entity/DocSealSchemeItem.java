package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.math.BigDecimal;

/** 印章方案里的一个章：用哪个章、盖在哪一页哪一点、多大 */
@Data
@TableName("doc_seal_scheme_item")
public class DocSealSchemeItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long schemeId;

    private Long sealId;

    private Integer page;

    // 与 DocLayoutField 同一处理：Lombok 的 getXPct 会让 Jackson 推断出 xpct，
    // 和前端期望的 xPct 形成两个键。字段改名 + @JsonProperty 固定对外 JSON 名，
    // @TableField 把数据库列名钉在 x_pct / y_pct（列名不改，零迁移）。
    @JsonProperty("xPct")
    @TableField("x_pct")
    private BigDecimal posX;

    @JsonProperty("yPct")
    @TableField("y_pct")
    private BigDecimal posY;

    private BigDecimal diameterPct;

    private BigDecimal diameterMm;

    private BigDecimal opacity;

    /** 1 = 骑缝章（兼容旧字段）：具体方向看 {@link #ridgeSide}。对外 JSON 只暴露 ridgeSide */
    @JsonIgnore
    private Integer ridge;

    /**
     * 骑缝方向：NONE 普通章 / RIGHT 跨 page 右缘与 page+1 左缘 / LEFT 跨 page 左缘与 page-1 右缘。
     * <p>
     * 与旧 {@code ridge} 双写：0/1 由本字段推导，老数据只有 ridge=1 时按 RIGHT 处理。
     */
    @JsonProperty("ridgeSide")
    @TableField("ridge_side")
    private String ridgeSide;
}
