package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 模板级盖章坐标，用百分比存。
 * <p>
 * 百分比与纸张大小、DPI 无关，换模板或换打印机时不用重配。
 */
@TableName("doc_seal_pos")
@Data
public class DocSealPos {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long templateId;
    private Long sealId;
    /** 页码，从 1 开始 */
    private Integer page;
    /** 左上角 X 占页面宽度的百分比 */
    private BigDecimal xPct;
    /** 左上角 Y 占页面高度的百分比（自页面顶部算） */
    private BigDecimal yPct;
    /** 印章直径占页面宽度的百分比（由直径 mm 换算，用于预览与旧数据兼容） */
    private BigDecimal diameterPct;
    /** 印章边长(mm)：公章 42、财务章 40…；有值时按实际页面尺寸换算，换纸张不变形 */
    private BigDecimal diameterMm;
    private BigDecimal opacity;
    private LocalDateTime createdAt;
}
