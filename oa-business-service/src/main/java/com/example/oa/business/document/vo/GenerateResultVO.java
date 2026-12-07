package com.example.oa.business.document.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 一键生成结果（B37）：最终文件 + 每一步的结果 + 验签结论。
 * <p>
 * 成功时 {@code steps} 全为 {@code ok=true}（未盖章那步 {@code skipped=true}）；
 * 失败时接口回 HTTP 400，{@code steps} 里最后一条就是停下的那步，带 {@code msg}。
 */
@Data
public class GenerateResultVO {

    private Long fileId;
    private String fileName;
    private String mime;
    private String downloadUrl;

    /** keepDocx=true 时额外保留的 docx 文件 id，否则 null */
    private Long docxFileId;

    private List<Step> steps = new ArrayList<>();

    /** sign=false 时为 null */
    private Verify verify;

    @Data
    public static class Step {
        private String name;
        private boolean ok;
        private boolean skipped;
        private String msg;

        public static Step ok(String name) {
            Step s = new Step();
            s.name = name;
            s.ok = true;
            return s;
        }

        public static Step skipped(String name) {
            Step s = new Step();
            s.name = name;
            s.ok = true;
            s.skipped = true;
            return s;
        }

        public static Step failed(String name, String msg) {
            Step s = new Step();
            s.name = name;
            s.ok = false;
            s.msg = msg;
            return s;
        }
    }

    @Data
    public static class Verify {
        private boolean valid;
        private String signer;
        private String certFingerprint;
        private Date signedAt;
        private String message;
    }
}
