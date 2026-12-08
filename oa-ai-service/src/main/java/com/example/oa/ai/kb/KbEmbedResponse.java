package com.example.oa.ai.kb;

import lombok.Data;

import java.util.List;

/**
 * embedding 出参（B49）。{@code model} + {@code version} 必须原样落库：
 * 检索只比对同版本向量，换模型/换池化方式就换 {@code version}，老向量自动失效而不是"混着算"。
 */
@Data
public class KbEmbedResponse {

    private List<float[]> vectors;
    private int dim;
    private String model;
    private String version;
    /** 本批耗时（毫秒），报告里的"单条耗时"由它统计。 */
    private long elapsedMs;
}
