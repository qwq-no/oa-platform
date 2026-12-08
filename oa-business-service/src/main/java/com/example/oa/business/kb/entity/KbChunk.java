package com.example.oa.business.kb.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 检索单元。{@code id} 就是将来答案里的引用编号，所以块一旦发布就不要再改内容
 * （重导入是软删旧块 + 插新块，id 会变，引用编号也随内容一起换）。
 */
@TableName("kb_chunk")
@Data
public class KbChunk {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long docId;
    /** 篇内顺序，从 1 开始。 */
    private Integer seq;
    /** 章节路径，如 {@code 差旅费管理办法 §3 住宿标准}。 */
    private String headingPath;
    private String content;
    /** 字数（去空白后的长度），与 {@code content} 一起落库，免得每次重算。 */
    private Integer contentLen;
    private Integer deleted;
    private LocalDateTime createdAt;
}
