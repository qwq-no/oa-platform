package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 电子印章素材（透明底 PNG）。 */
@TableName("doc_seal")
@Data
public class DocSeal {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    /** 印章形状：CIRCLE / SQUARE / RECT */
    private String shape;
    /** 物理宽高(mm)：圆形与方形相等，长方形按实际宽高 */
    private java.math.BigDecimal widthMm;
    private java.math.BigDecimal heightMm;
    private Long deptId;
    /** 相对存储根目录的路径 */
    private String imagePath;
    private String ownerId;
    private Integer active;
    private LocalDateTime createdAt;
}
