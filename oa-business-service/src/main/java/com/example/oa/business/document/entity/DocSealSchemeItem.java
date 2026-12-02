package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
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

    private BigDecimal xPct;

    private BigDecimal yPct;

    private BigDecimal diameterPct;

    private BigDecimal diameterMm;

    private BigDecimal opacity;
}
