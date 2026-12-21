package com.example.oa.business.document.detect;

import com.example.oa.business.document.extract.DirectionResolver;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.UnderlinePatterns;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 空白锚点扫描：找模板里"该填值的地方"，不依赖 {@code ${占位符}}。
 * <p>
 * 真实公文模板大量是"标签 + 下划线/空白"，没人会主动写占位符。这里按规则扫出候选位置，
 * 每条候选记录"在原文的哪里"（段落号 / 表格单元格 + 字符区间）以及左邻的标签文本。
 * 坐标（纸面百分比）由后续的 PDF 反查补上，本类只负责"哪里要填"。
 * <p>
 * 规则偏保守：宁可不报，也不把正文里的空白当成字段（精度优先）。
 */
@Component
public class BlankAnchorScanner {

    /** 横线型：连续下划线（半角/全角） */
    private static final Pattern UNDERSCORE = Pattern.compile("[_＿]{3,}");
    /** 点线型：连续英文句点或全角句号 */
    private static final Pattern DOTS = Pattern.compile("[.．]{4,}");
    /** 省略号型：中文模板常见（"……"） */
    private static final Pattern ELLIPSIS = Pattern.compile("[…]{2,}");
    /** 空白型：连续空格（半角/全角），必须紧跟标签才有意义 */
    private static final Pattern BLANKS = Pattern.compile("[\\u0020\\u00a0\\u3000]{3,}");
    /**
     * 短表单行里空白后面允许的固定尾字：单位、年月日、数量/期限等。
     * 空白夹在正文中间（右侧还有普通文字）时不认；只有整段收尾是这些固定字才收。
     */
    private static final Pattern FIXED_TAIL = Pattern.compile(
            "(?i)^(?:[0-9]+|年|月|日|时|分|元|万元|亿元|角|台|套|件|个|人|份|次|天|小时|分钟"
                    + "|公斤|千克|克|吨|箱|包|袋|米|平方米|立方米|㎡|m³|kgs?|cbm|mt|pcs|usd|rmb|cny"
                    + "|%|/|[()（）:：])+$");
    /** 假标签：Word 的自动编号、样式名，不是字段名 */
    private static final Pattern FAKE_LABEL = Pattern.compile("^(格式|样式|表|图)\\s*\\d+$");
    /** 一行超过这个长度还带大段空白，多半是两端对齐的正文，不是表单行 */
    private static final int FORM_LINE_MAX_LEN = 40;

    private static final int LABEL_MAX_LEN = 24;
    /** 下划线型至少要有这么长，太短的大概率是下脚标或装饰 */
    private static final int MIN_UNDERLINE_LEN = 3;
    /**
     * 单字标签视为"碎片"：年月日、男、女、是、否、省、市、区这类单独没意义、
     * 拼起来才有意义（"2026 年 12 月 5 日" 其实只填一个日期）。中文表单的字段名几乎都 ≥2 字，
     * 所以用"长度"当判据比维护一张词表更稳，也不会漏掉没见过的碎片。
     */
    private static final int FRAGMENT_LABEL_LEN = 1;
    /** 碎片之间只隔着"年/月/日"和空格，间距超过这个数就不认为是一组 */
    private static final int FRAGMENT_MAX_GAP = 3;
    private static final String RULE_FRAGMENT_MERGED = "碎片合并";
    /** "委托编号：" 这种冒号结尾、后面什么都没有的，也是填空位（值直接写在冒号后） */
    private static final String RULE_COLON_TAIL = "冒号结尾";
    /** 冒号结尾型只认短行，长句结尾的冒号多半是正文里的引导语 */
    private static final int COLON_TAIL_MAX_LEN = 30;
    /** 冒号结尾型的标签必须够短：字段名不会是一整句话 */
    private static final int COLON_TAIL_LABEL_MAX = 8;
    /** 带序号或标点的"标签"是章节标题，不是字段名 */
    private static final Pattern COLON_TAIL_BAD_LABEL =
            Pattern.compile(".*[0-9０-９.,、．:：;；()（）\\[\\]【】].*");
    /** 引导语：后面跟的是正文段落，不是值 */
    private static final Pattern COLON_TAIL_LEAD_IN = Pattern.compile(
            ".*(以下|下列|如下|包括|职责|义务|要求|办法|情况|内容|事项|步骤|流程|原则|规定|细则|说明|详见|应当|必须).*");
    /** 冒号结尾型没有可见占位符，长度按 1 个字符记（只是给个"这里要填"的标记） */
    private static final int COLON_TAIL_MIN_LEN = 1;

    private static final String WHERE_PARAGRAPH = "PARA";
    private static final String WHERE_CELL = "CELL";

    private static final String RULE_UNDERLINE_TEXT = "下划线字符";
    private static final String RULE_UNDERLINE_FORMAT = "下划线格式";
    private static final String RULE_DOTS = "点线";
    private static final String RULE_BLANKS = "连续空白";

    /**
     * 一条候选填空位。
     *
     * @param where          PARA / CELL
     * @param tableIndex     表格序号（PARA 为 -1）
     * @param row            物理行号（PARA 为 -1）
     * @param col            物理列号（PARA 为 -1）
     * @param paragraphIndex 段落序号（与 DocGridParser 的编号一致；单元格内为该单元格内段落号）
     * @param charStart      在所属文本中的起始字符偏移
     * @param charLen        长度（字符数）
     * @param label          左侧标签文本（已去掉尾部冒号），可能为空
     * @param rule           命中的规则名
     */
    public record Candidate(String where, int tableIndex, int row, int col, int paragraphIndex,
                            int charStart, int charLen, String label, String rule) {

        public boolean hasLabel() {
            return label != null && !label.isBlank();
        }

        public String normalizedLabel() {
            return hasLabel() ? DirectionResolver.normalizeLabel(label) : "";
        }

        @Override
        public String toString() {
            String at = WHERE_CELL.equals(where)
                    ? "表" + tableIndex + " 行" + row + " 列" + col
                    : "段落" + paragraphIndex;
            return at + " [" + charStart + "+" + charLen + "] 规则=" + rule
                    + " 标签=" + (hasLabel() ? label : "<无>");
        }
    }

    /**
     * 表格单元格的整体形态：段落数、非空段落数、整格文本长度。
     * 用来把长正文格（客户端/服务器流程图、开题综述正文）与真正的短表单格区分开。
     */
    private record CellShape(int paragraphCount, int nonEmptyParagraphs, int textLength) {
    }

    public List<Candidate> scan(InputStream in) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(in)) {
            return scan(doc);
        }
    }

    public List<Candidate> scan(XWPFDocument doc) {
        List<Candidate> out = new ArrayList<>();
        int paragraphIndex = 0;
        int tableIndex = 0;
        for (IBodyElement element : doc.getBodyElements()) {
            if (element instanceof XWPFParagraph p) {
                out.addAll(scanParagraph(p, paragraphIndex, -1, -1, -1, null, null));
                // 与 DocGridParser 对齐：每个正文段落都占一个序号
                paragraphIndex++;
            } else if (element instanceof XWPFTable table) {
                scanTable(table, tableIndex, out);
                tableIndex++;
            }
        }
        return out;
    }

    private void scanTable(XWPFTable table, int tableIndex, List<Candidate> out) {
        int rowIndex = 0;
        for (XWPFTableRow row : table.getRows()) {
            List<XWPFTableCell> cells = row.getTableCells();
            int colIndex = 0;
            for (XWPFTableCell cell : cells) {
                // 空值格的标签在左邻单元格里（"合同编号 | ______" 这种标准写法）
                String leftLabel = colIndex > 0 ? cleanLabel(cells.get(colIndex - 1).getText()) : null;
                CellShape shape = shapeOf(cell);
                // 单元格文本是多段拼起来的，锚点偏移要累加到"整格"上才能写回
                int baseOffset = 0;
                for (XWPFParagraph p : cell.getParagraphs()) {
                    out.addAll(shift(scanParagraph(p, 0, tableIndex, rowIndex, colIndex, leftLabel, shape),
                            baseOffset));
                    baseOffset += paragraphText(p).length();
                }
                colIndex++;
            }
            rowIndex++;
        }
    }

    private CellShape shapeOf(XWPFTableCell cell) {
        List<XWPFParagraph> paragraphs = cell.getParagraphs();
        int nonEmpty = 0;
        int textLength = 0;
        for (XWPFParagraph p : paragraphs) {
            String text = paragraphText(p);
            textLength += text.length();
            if (!text.isBlank()) {
                nonEmpty++;
            }
        }
        return new CellShape(paragraphs.size(), nonEmpty, textLength);
    }

    /** 把段内偏移平移到"整格"坐标上 */
    private List<Candidate> shift(List<Candidate> candidates, int base) {
        if (base == 0) {
            return candidates;
        }
        List<Candidate> out = new ArrayList<>(candidates.size());
        for (Candidate c : candidates) {
            out.add(new Candidate(c.where(), c.tableIndex(), c.row(), c.col(), c.paragraphIndex(),
                    c.charStart() + base, c.charLen(), c.label(), c.rule()));
        }
        return out;
    }

    private String paragraphText(XWPFParagraph p) {
        String text = p.getText();
        return text == null ? "" : text;
    }

    private List<Candidate> scanParagraph(XWPFParagraph p, int paragraphIndex,
                                          int tableIndex, int row, int col, String fallbackLabel,
                                          CellShape shape) {
        String where = tableIndex >= 0 ? WHERE_CELL : WHERE_PARAGRAPH;
        List<Candidate> out = new ArrayList<>();
        String text = p.getText();
        if (text == null || text.isBlank()) {
            return out;
        }
        // 表格里的长正文格（多段成句或整格很长）不扫连续空白/冒号结尾，
        // 否则流程图里的对齐空格、正文里的小节标题都会变成字段；下划线仍保留。
        boolean longCell = shape != null
                && (shape.textLength() > FORM_LINE_MAX_LEN || shape.nonEmptyParagraphs() > 1);

        // 1) 下划线格式的空 run —— Word 里最标准的"填空位"写法
        int offset = 0;
        for (XWPFRun run : p.getRuns()) {
            String runText = runText(run);
            if (isBlankPlaceholderRun(run, runText)) {
                out.add(build(where, tableIndex, row, col, paragraphIndex, offset,
                        Math.max(runText.length(), MIN_UNDERLINE_LEN), text, RULE_UNDERLINE_FORMAT, fallbackLabel));
            }
            offset += runText.length();
        }

        // 2) 字符层面的规则
        addMatches(out, UNDERSCORE.matcher(text), RULE_UNDERLINE_TEXT, where, tableIndex, row, col,
                paragraphIndex, text, MIN_UNDERLINE_LEN, fallbackLabel);
        addMatches(out, DOTS.matcher(text), RULE_DOTS, where, tableIndex, row, col,
                paragraphIndex, text, MIN_UNDERLINE_LEN, fallbackLabel);
        addMatches(out, ELLIPSIS.matcher(text), RULE_DOTS, where, tableIndex, row, col,
                paragraphIndex, text, MIN_UNDERLINE_LEN, fallbackLabel);
        if (!longCell) {
            addMatches(out, BLANKS.matcher(text), RULE_BLANKS, where, tableIndex, row, col,
                    paragraphIndex, text, MIN_UNDERLINE_LEN, fallbackLabel);
        }

        // 3) 冒号结尾型："委托编号："，值就写在冒号后面
        // 表格单元格里只有整格就是一个短标签（无其他段落）时才收；
        // 长正文格或带多个空段落的大签名区（评审老师签字）都不算字段。
        boolean shortCellLabel = shape == null
                || (shape.paragraphCount() == 1 && shape.textLength() <= COLON_TAIL_MAX_LEN);
        String trimmedEnd = text.replaceAll("[\\s\\u00a0\\u3000]+$", "");
        if (!longCell && shortCellLabel
                && trimmedEnd.length() >= 2 && trimmedEnd.length() <= COLON_TAIL_MAX_LEN
                && (trimmedEnd.endsWith("：") || trimmedEnd.endsWith(":"))) {
            int colonAt = trimmedEnd.length() - 1;
            String label = labelBefore(trimmedEnd, colonAt);
            if (!label.isBlank() && label.length() <= COLON_TAIL_LABEL_MAX
                    && !isFakeLabel(label)
                    && !COLON_TAIL_BAD_LABEL.matcher(label).matches()
                    && !COLON_TAIL_LEAD_IN.matcher(label).matches()) {
                out.add(new Candidate(where, tableIndex, row, col, paragraphIndex,
                        trimmedEnd.length(), COLON_TAIL_MIN_LEN, label, RULE_COLON_TAIL));
            }
        }

        return mergeFragments(dedupe(out));
    }

    /**
     * 碎片合并：同一行里紧挨着的多个"单字标签"候选合成一条。
     * <p>
     * {@code ____ 年 ____ 月 ____ 日} 扫描出来是三段空白，但人只填一个日期，
     * 三条独立锚点既没法用也没法排。合并成一条后，标签取组里第一个像字段名的那个。
     */
    private List<Candidate> mergeFragments(List<Candidate> sorted) {
        List<Candidate> out = new ArrayList<>();
        int i = 0;
        while (i < sorted.size()) {
            Candidate first = sorted.get(i);
            if (!isFragment(first)) {
                out.add(first);
                i++;
                continue;
            }
            int end = i;
            while (end + 1 < sorted.size()) {
                Candidate prev = sorted.get(end);
                Candidate next = sorted.get(end + 1);
                int gap = next.charStart() - (prev.charStart() + prev.charLen());
                if (gap > FRAGMENT_MAX_GAP) {
                    break;
                }
                if (!isFragment(next) && !isFragment(prev)) {
                    break;
                }
                end++;
            }
            if (end == i) {
                // 孤立碎片：保留位置，但不当成字段名（标签留空，等人指定）
                out.add(new Candidate(first.where(), first.tableIndex(), first.row(), first.col(),
                        first.paragraphIndex(), first.charStart(), first.charLen(), "", first.rule()));
            } else {
                Candidate last = sorted.get(end);
                String label = sorted.subList(i, end + 1).stream()
                        .map(Candidate::label)
                        .filter(l -> l != null && l.length() > FRAGMENT_LABEL_LEN)
                        .findFirst()
                        .orElse("");
                out.add(new Candidate(first.where(), first.tableIndex(), first.row(), first.col(),
                        first.paragraphIndex(), first.charStart(),
                        last.charStart() + last.charLen() - first.charStart(),
                        label, RULE_FRAGMENT_MERGED));
            }
            i = end + 1;
        }
        return out;
    }

    private boolean isFragment(Candidate c) {
        return c.hasLabel() && c.label().length() <= FRAGMENT_LABEL_LEN;
    }

    private void addMatches(List<Candidate> out, Matcher m, String rule, String where,
                            int tableIndex, int row, int col, int paragraphIndex,
                            String text, int minLen, String fallbackLabel) {
        while (m.find()) {
            int start = m.start();
            int len = m.end() - m.start();
            if (len < minLen) {
                continue;
            }
            // 空白型：前面没字就是缩进，不是填空位；长行里的空白多半是排版
            String label = labelBefore(text, start);
            if (RULE_BLANKS.equals(rule)) {
                if (text.length() > FORM_LINE_MAX_LEN) {
                    continue;
                }
                if (label.isBlank() && cleanLabel(fallbackLabel).isBlank()) {
                    continue;
                }
                // 有文字却取不出标签（典型是"评审老师签字："后面跟空格），不能借左邻格
                // 的标签冒充字段；纯空格值格才允许用左邻格标签。
                if (label.isBlank() && !text.substring(0, start).isBlank()) {
                    continue;
                }
                // 空白后面必须已经到行尾，或只剩单位/年月日这类固定尾字；
                // "客户端   信号传输层   服务器端" 这种夹在正文中间的空白不收
                String tail = text.substring(m.end()).trim();
                if (!tail.isEmpty() && !isFixedTail(tail)) {
                    continue;
                }
            }
            out.add(build(where, tableIndex, row, col, paragraphIndex, start, len, text, rule, fallbackLabel));
        }
    }

    private Candidate build(String where, int tableIndex, int row, int col, int paragraphIndex,
                            int charStart, int charLen, String text, String rule, String fallbackLabel) {
        String label = labelBefore(text, charStart);
        if (label.isBlank()) {
            label = cleanLabel(fallbackLabel);
        }
        if (isFakeLabel(label)) {
            label = "";
        }
        return new Candidate(where, tableIndex, row, col, paragraphIndex, charStart, charLen, label, rule);
    }

    /** 空白后面的短尾是否只是固定单位/年月日（去掉下划线占位和空白后判断） */
    private boolean isFixedTail(String tail) {
        String s = tail.replaceAll("[_＿.．…\\s\\u00a0\\u3000]", "");
        return !s.isEmpty() && s.length() <= 12 && FIXED_TAIL.matcher(s).matches();
    }

    /** "格式1""样式4"这类是 Word 的自动编号/样式名，不是字段名 */
    private boolean isFakeLabel(String label) {
        return label != null && FAKE_LABEL.matcher(label).matches();
    }

    /** 单元格文本当标签用：只取一段，过长的说明是正文段落而不是字段名 */
    static String cleanLabel(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace('\n', ' ').trim();
        if (s.length() > LABEL_MAX_LEN) {
            return "";
        }
        return labelBefore(s + '：', s.length());
    }

    /** 取候选位置左边的标签：截到上一个分隔符为止，去掉冒号与空白 */
    static String labelBefore(String text, int charStart) {
        if (charStart <= 0) {
            return "";
        }
        String prefix = text.substring(0, charStart);
        int cut = -1;
        for (int i = prefix.length() - 1; i >= 0; i--) {
            char c = prefix.charAt(i);
            if (c == ':' || c == '：' || c == '|' || c == '\t' || c == '；' || c == ';'
                    || c == '，' || c == ',' || c == '。') {
                cut = i;
                break;
            }
        }
        String label = cut >= 0 ? prefix.substring(cut + 1) : prefix;
        label = label.trim();
        // 只有数字/符号的"标签"不是字段名
        if (label.isEmpty() || label.length() > LABEL_MAX_LEN) {
            return "";
        }
        boolean hasCjk = label.codePoints().anyMatch(cp -> Character.UnicodeScript.of(cp)
                == Character.UnicodeScript.HAN);
        boolean hasLetter = label.codePoints().anyMatch(Character::isLetter);
        if (!hasCjk && !hasLetter) {
            return "";
        }
        return label;
    }

    private boolean isBlankPlaceholderRun(XWPFRun run, String runText) {
        if (run.getUnderline() == null || run.getUnderline() == UnderlinePatterns.NONE) {
            return false;
        }
        if (runText.isEmpty()) {
            // 纯格式的空 run：Word 会画出下划线，字符长度未知，按规则下限估
            return true;
        }
        // 下划线 run 里放的是空格/下划线字符，本质还是填空位
        return runText.trim().isEmpty() || runText.matches("[_＿.．\\s]+");
    }

    private String runText(XWPFRun run) {
        String t = run.text();
        return t == null ? "" : t;
    }

    /** 同一位置可能被多条规则命中（比如下划线格式 + 下划线字符），保留字符规则那条 */
    private List<Candidate> dedupe(List<Candidate> candidates) {
        List<Candidate> out = new ArrayList<>();
        for (Candidate c : candidates) {
            boolean dup = out.stream().anyMatch(o -> o.paragraphIndex() == c.paragraphIndex()
                    && o.tableIndex() == c.tableIndex()
                    && Math.abs(o.charStart() - c.charStart()) < 2
                    && Math.abs(o.charLen() - c.charLen()) < 2);
            if (!dup) {
                out.add(c);
            }
        }
        return out;
    }
}
