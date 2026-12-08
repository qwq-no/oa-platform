package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 摘要压缩请求（B52）：轮数超过阈值时，把"旧摘要 + 最早 2 轮"折成一段 ≤120 字的摘要。
 * <p>
 * 只压"用户关心什么、已确认什么"，不求覆盖所有细节——细节留在最近 2 轮原文里。
 */
@Data
public class KbSummarizeRequest {

    /** 上一轮的摘要，可为空（服务端兜底压缩） */
    private String summary;
    /** 要折进摘要的旧轮次，按时间正序 */
    private List<KbRound> rounds = new ArrayList<>();
}
