package com.example.oa.ai.kb;

import lombok.Data;

import java.util.List;

/** embedding 入参（B49）：一批文本，上限 32 条（约 4ms/条，再大只是拖长单次响应）。 */
@Data
public class KbEmbedRequest {

    private List<String> texts;
}
