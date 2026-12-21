package com.example.oa.business.document.detect;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B116：长正文格里的对齐空格/小节冒号不再产出填空候选；短表单的空格尾仍能识别。
 */
class BlankAnchorScannerLongCellTest {

    private static final Path FIXTURE =
            Paths.get("..", "test", "fixtures", "detect", "kaiti-desensitized.docx");

    @Test
    void 开题报告的正文空格与冒号小节标题不产出候选() throws Exception {
        try (InputStream in = Files.newInputStream(FIXTURE)) {
            List<BlankAnchorScanner.Candidate> candidates = new BlankAnchorScanner().scan(in);
            assertThat(candidates).noneMatch(c -> c.label() != null
                    && (c.label().contains("客户端") || c.label().contains("视频")
                    || c.label().contains("开题综述") || c.label().contains("评审老师")
                    || c.label().contains("课题") || c.label().contains("点击")));
        }
    }

    @Test
    void 空白夹在正文中间不认但固定单位尾可认() throws Exception {
        try (XWPFDocument doc = new XWPFDocument()) {
            addParagraph(doc, "客户端   信号传输层   服务器端");
            addParagraph(doc, "金额   元");
            List<BlankAnchorScanner.Candidate> candidates = new BlankAnchorScanner().scan(doc);

            assertThat(candidates).noneMatch(c -> c.label() != null && c.label().contains("客户端"));
            assertThat(candidates).anyMatch(c -> c.label() != null && c.label().equals("金额"));
        }
    }

    private void addParagraph(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.createRun().setText(text);
    }
}
