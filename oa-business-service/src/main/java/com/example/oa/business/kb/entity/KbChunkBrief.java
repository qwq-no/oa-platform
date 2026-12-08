package com.example.oa.business.kb.entity;

import lombok.Data;

/**
 * 重建 BM25 索引时的轻量投影：只取 id / docId / content，不把整行实体读出来。
 * <p>
 * 别名带 {@code AS} 是为了让 MyBatis 的自动映射对上驼峰属性名
 * （这条查询走注解 SQL，不走 MyBatis-Plus 的列名解析）。
 */
@Data
public class KbChunkBrief {

    private Long id;
    private Long docId;
    private String headingPath;
    private String content;
}
