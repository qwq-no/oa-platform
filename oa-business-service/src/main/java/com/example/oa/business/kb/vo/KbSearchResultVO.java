package com.example.oa.business.kb.vo;

import lombok.Data;

import java.util.List;

/** 检索出参。本批只检索、不生成、不落库（问答日志是 48 的事）。 */
@Data
public class KbSearchResultVO {

    private List<KbSearchItemVO> items;
}
