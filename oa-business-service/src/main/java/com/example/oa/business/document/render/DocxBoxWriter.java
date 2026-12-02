package com.example.oa.business.document.render;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * 按坐标框往 docx 里写值。
 * <p>
 * docx 没有"按百分比定位"的概念，所以每个值放成一个<b>浮动文本框</b>（wps:txbx），
 * 以页面左上角为锚点（positionH/V relativeFrom="page"），宽高取自锚点框。
 * 这样坐标框那套位置在 Word / WPS 里同样成立。
 * <p>
 * 注意：文本框必须挂在<b>正文段落</b>上。曾经挂在 {@code getParagraphs()} 的最后一个段落，
 * 结果那个段落在表格单元格里，整个图形被 Word/LO 丢弃，页面看起来是空的。
 * <p>
 * 已知限制：只处理第 1 页（多页模板暂时不铺页）。
 */
@Slf4j
@Component
public class DocxBoxWriter {

    /** 1 twip = 635 EMU；docx 页面尺寸以 twip 记，EMU 是 DrawingML 的单位 */
    private static final long EMU_PER_TWIP = 635L;
    /** A4 兜底尺寸（twip）：11906 x 16838 */
    private static final long DEFAULT_PAGE_W = 11906L;
    private static final long DEFAULT_PAGE_H = 16838L;

    /**
     * 一个待写入的坐标框。
     *
     * @param xPct 左边界，页面百分比
     * @param yPct 上边界，页面百分比
     * @param wPct 宽度，页面百分比
     * @param hPct 高度，页面百分比
     */
    public record BoxText(int page, float xPct, float yPct, float wPct, float hPct, String text,
                          float fontSize, boolean bold, String align, String color, String fontFamily) {
    }

    public byte[] write(byte[] docx, List<BoxText> boxes) {
        if (boxes == null || boxes.isEmpty()) {
            return docx;
        }
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            long[] page = pageSizeTwips(doc);
            long pageWEmu = page[0] * EMU_PER_TWIP;
            long pageHEmu = page[1] * EMU_PER_TWIP;

            // 专门为此新建一个正文段落：放在 body 末尾，不占版面（里面只有浮动图形）
            XWPFParagraph host = doc.createParagraph();
            host.setSpacingBefore(0);
            host.setSpacingAfter(0);

            int boxId = 1;
            int written = 0;
            for (BoxText box : boxes) {
                if (box.text() == null || box.text().isBlank()) {
                    continue;
                }
                if (box.page() > 1) {
                    log.warn("docx 只支持第 1 页的坐标框，跳过第 {} 页的值: {}", box.page(), box.text());
                    continue;
                }
                long cx = Math.max(120_000L, Math.round(pageWEmu * (double) box.wPct() / 100d));
                float size = box.fontSize() <= 0 ? 11f : box.fontSize();
                // 原始框高（可能只有一行字的一半），后面按它算基线
                long rawH = Math.round(pageHEmu * (double) box.hPct() / 100d);
                long minCy = Math.round(size * 1.25f * 12700L);
                long cy = Math.max(minCy, rawH);
                long x = Math.round(pageWEmu * (double) box.xPct() / 100d);
                long y = Math.round(pageHEmu * (double) box.yPct() / 100d);

                // 一行高的小框：标签在单元格里居中排，值的基线要落在框高 60% 处才对得齐。
                // 文本框从框顶开始排字，实测首行基线在 1.07×字号处（含行距），据此上移。
                boolean thin = rawH <= Math.round(size * 1.6f * 12700L);
                if (thin) {
                    double deltaEmu = (1.07d * size - 0.6d * (rawH / 12700d)) * 12700d;
                    y = Math.max(0L, Math.round(y - deltaEmu));
                }
                XWPFRun run = host.createRun();
                addTextBox(run, boxId, x, y, cx, cy, box);
                boxId++;
                written++;
            }
            log.info("docx 坐标框写入 {} 个值", written);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            log.error("docx 按坐标写值失败", e);
            throw new com.example.oa.common.exception.BusinessException("docx 写值失败: " + e.getMessage());
        }
    }

    /** 页面尺寸（twip）：取 sectPr 的 pgSz，取不到按 A4 */
    private long[] pageSizeTwips(XWPFDocument doc) {
        try {
            var body = doc.getDocument().getBody();
            if (body != null && body.getSectPr() != null && body.getSectPr().getPgSz() != null) {
                // XmlBeans 的 getW() 返回 Object（ST_TwipsMeasure），统一走字符串转数字
                Object w = body.getSectPr().getPgSz().getW();
                Object h = body.getSectPr().getPgSz().getH();
                if (w != null && h != null) {
                    long wl = Long.parseLong(String.valueOf(w).trim());
                    long hl = Long.parseLong(String.valueOf(h).trim());
                    if (wl > 0 && hl > 0) {
                        return new long[]{wl, hl};
                    }
                }
            }
        } catch (Exception ignored) {
            // 取不到就用 A4
        }
        return new long[]{DEFAULT_PAGE_W, DEFAULT_PAGE_H};
    }

    private void addTextBox(XWPFRun run, int id, long x, long y, long cx, long cy, BoxText box) throws Exception {
        // 整段 <w:r> 一起解析再塞回 run：只塞 <w:drawing> 的话 POI 会再包一层，
        // 变成 <w:drawing><w:drawing>，LibreOffice/Word 会直接丢掉这个图形
        String runXml = "<w:r " + NS + "><w:drawing>"
                + drawingXml(id, x, y, cx, cy, box) + "</w:drawing></w:r>";
        CTR parsed = CTR.Factory.parse(runXml);
        run.getCTR().set(parsed);
    }

    private static final String NS = """
            xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
            xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
            xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"
            xmlns:wps="http://schemas.microsoft.com/office/word/2010/wordprocessingShape"
            """;

    private String drawingXml(int id, long x, long y, long cx, long cy, BoxText box) {
        float size = box.fontSize() <= 0 ? 11f : box.fontSize();
        int halfPoints = Math.max(2, Math.round(size * 2));
        String color = box.color() == null || box.color().isBlank()
                ? "000000" : box.color().replace("#", "");
        String align = switch (box.align() == null ? "LEFT" : box.align().toUpperCase()) {
            case "CENTER" -> "center";
            case "RIGHT" -> "right";
            default -> "left";
        };
        String font = escape(box.fontFamily() == null || box.fontFamily().isBlank()
                ? "宋体" : box.fontFamily());
        String text = escape(box.text().replace("\r", "").replace("\n", " "));
        String bold = box.bold() ? "<w:b/>" : "";

        return """
                  <wp:anchor distT="0" distB="0" distL="0" distR="0" simplePos="0"
                      relativeHeight="%1$d" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">
                    <wp:simplePos x="0" y="0"/>
                    <wp:positionH relativeFrom="page"><wp:posOffset>%2$d</wp:posOffset></wp:positionH>
                    <wp:positionV relativeFrom="page"><wp:posOffset>%3$d</wp:posOffset></wp:positionV>
                    <wp:extent cx="%4$d" cy="%5$d"/>
                    <wp:effectExtent l="0" t="0" r="0" b="0"/>
                    <wp:wrapNone/>
                    <wp:docPr id="%1$d" name="Box %1$d"/>
                    <wp:cNvGraphicFramePr/>
                    <a:graphic>
                      <a:graphicData uri="http://schemas.microsoft.com/office/word/2010/wordprocessingShape">
                        <wps:wsp>
                          <wps:cNvSpPr txBox="1"/>
                          <wps:spPr>
                            <a:xfrm><a:off x="0" y="0"/><a:ext cx="%4$d" cy="%5$d"/></a:xfrm>
                            <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
                            <a:noFill/><a:ln><a:noFill/></a:ln>
                          </wps:spPr>
                          <wps:txbx>
                            <w:txbxContent>
                              <w:p>
                                <w:pPr>
                                  <w:spacing w:before="0" w:after="0" w:line="240" w:lineRule="auto"/>
                                  <w:jc w:val="%6$s"/>
                                  <w:rPr>
                                    <w:rFonts w:ascii="%7$s" w:hAnsi="%7$s" w:eastAsia="%7$s"/>
                                    %8$s<w:sz w:val="%9$d"/><w:color w:val="%10$s"/>
                                  </w:rPr>
                                </w:pPr>
                                <w:r>
                                  <w:rPr>
                                    <w:rFonts w:ascii="%7$s" w:hAnsi="%7$s" w:eastAsia="%7$s"/>
                                    %8$s<w:sz w:val="%9$d"/><w:color w:val="%10$s"/>
                                  </w:rPr>
                                  <w:t xml:space="preserve">%11$s</w:t>
                                </w:r>
                              </w:p>
                            </w:txbxContent>
                          </wps:txbx>
                          <wps:bodyPr rot="0" spcFirstLastPara="0" vertOverflow="overflow"
                              horzOverflow="overflow" vert="horz" wrap="square" lIns="0" tIns="0"
                              rIns="0" bIns="0" anchor="t" anchorCtr="0"><a:noAutofit/></wps:bodyPr>
                        </wps:wsp>
                      </a:graphicData>
                    </a:graphic>
                  </wp:anchor>
                """.formatted(id, x, y, cx, cy, align, font, bold, halfPoints, color, text);
    }

    private String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
