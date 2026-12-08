package com.example.oa.business.kb.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 导入结果：多少篇、多少块、跳过了什么、哪几篇失败。 */
@Data
public class KbImportResultVO {

    /** 成功导入（含覆盖重导入）的篇数。 */
    private int docs;
    /** 本次落库的切分块总数。 */
    private int chunks;
    /** 本次成功补上向量的块数（B49）。ai 服务不可用时为 0，检索自动退回 BM25。 */
    private int embedded;
    /** 刻意跳过的文件（如以 _ 开头的目录索引），不是错误。 */
    private List<String> skipped = new ArrayList<>();
    /** 单篇失败不影响其它篇，逐条收集。 */
    private List<Error> errors = new ArrayList<>();

    @Data
    public static class Error {
        private final String file;
        private final String reason;

        public Error(String file, String reason) {
            this.file = file;
            this.reason = reason;
        }
    }
}
