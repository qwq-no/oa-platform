package com.example.oa.business.document.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文本规则抽取（B34）：把"人写的一段文字"按已知标签切成字段值。
 * <p>
 * 精度优先的取舍：<b>宁可漏，不许错</b>。凡是不能确定归属的片段，一律不填值——
 * 空着让用户自己填，比填错一个"开题日期"更便宜。
 * <p>
 * 三种模式：
 * <ul>
 *   <li><b>A 键值同段</b>：{@code 姓名：小明}；`；，。、换行` 只是切段，不是值终点，
 *       后面不以标签开头的段视为上一字段的延续（{@code 住址：苏州，江苏} → {@code 苏州，江苏}）；</li>
 *   <li><b>B 并列式</b>：{@code 姓名、年龄分别是 小明、17}，标签数与值数不一致就整组丢弃；</li>
 *   <li><b>C 换行式</b>：标签独占一行、值在下一行。</li>
 * </ul>
 * 标签匹配允许内部空格（{@code 船 公 司} 能匹配 {@code 船公司}），并按长度降序匹配，
 * 避免「姓名」吃掉「姓名拼音」。
 */
public final class TextRuleParser {

    /** 值的长度上限：再长就不是一个字段值了，多半是把整段正文吞了进来 */
    public static final int MAX_VALUE_LEN = 40;

    /** 多行值最多收集 12 行（地址/备注这类最多占用一小段） */
    private static final int MAX_CONT_LINES = 12;

    private TextRuleParser() {
    }

    /** @param aliases 字典里的 synonyms；可为空 */
    public record FieldSpec(String key, String label, List<String> aliases) {
    }

    /** @param pattern 命中模式：A / B / C，用于日志与证据 */
    public record Hit(String key, String label, String value, String evidence, String pattern) {
    }

    public record Result(List<Hit> hits, List<String> unmatchedKeys, List<String> notes) {
    }

    private record KnownLabel(String key, String text, String flat) {
    }

    public static Result parse(String text, List<FieldSpec> specs) {
        List<String> allKeys = specs == null ? List.of()
                : specs.stream().map(FieldSpec::key).filter(k -> k != null && !k.isBlank()).toList();
        if (text == null || text.isBlank() || specs == null || specs.isEmpty()) {
            return new Result(List.of(), allKeys, List.of());
        }

        List<KnownLabel> labels = buildLabels(specs);
        if (labels.isEmpty()) {
            return new Result(List.of(), allKeys, List.of("没有任何已知标签，规则层无法工作"));
        }

        Ctx ctx = new Ctx(text, labels);
        ctx.runModeParallel();
        ctx.runModeNextLine();
        ctx.runModeInline();

        List<String> unmatched = new ArrayList<>();
        for (String key : allKeys) {
            if (!ctx.hitKeys.contains(key)) {
                unmatched.add(key);
            }
        }
        return new Result(List.copyOf(ctx.hits), unmatched, List.copyOf(ctx.notes));
    }

    // ================= 上下文 =================

    private static final class Ctx {
        final String raw;
        final char[] work;
        final String norm;
        final List<KnownLabel> labels;
        final Set<String> labelFlats = new LinkedHashSet<>();
        final Map<String, String> keyOfFlat = new LinkedHashMap<>();
        final List<Hit> hits = new ArrayList<>();
        final Set<String> hitKeys = new LinkedHashSet<>();
        final List<String> notes = new ArrayList<>();
        final List<int[]> lines = new ArrayList<>();

        Ctx(String raw, List<KnownLabel> labels) {
            this.raw = raw;
            this.work = raw.toCharArray();
            this.labels = labels;
            for (KnownLabel l : labels) {
                labelFlats.add(l.flat());
                keyOfFlat.putIfAbsent(l.flat(), l.key());
            }
            this.norm = normalize(raw);
            int pos = 0;
            while (true) {
                int nl = raw.indexOf('\n', pos);
                int end = nl < 0 ? raw.length() : nl;
                lines.add(new int[]{pos, end});
                if (nl < 0) {
                    break;
                }
                pos = nl + 1;
            }
        }

        void mask(int start, int end) {
            for (int i = start; i < end && i < work.length; i++) {
                work[i] = ' ';
            }
        }

        boolean masked(int lineIndex) {
            int[] l = lines.get(lineIndex);
            for (int i = l[0]; i < l[1]; i++) {
                if (work[i] != ' ') {
                    return false;
                }
            }
            return true;
        }

        String lineRaw(int i) {
            int[] l = lines.get(i);
            return raw.substring(l[0], l[1]);
        }

        // ---------- 模式 B：并列式 ----------

        void runModeParallel() {
            for (int i = 0; i < lines.size(); i++) {
                if (masked(i)) {
                    continue;
                }
                String line = lineRaw(i);
                if (line.isBlank()) {
                    continue;
                }
                String n = normalize(line);
                int sep = findParallelSeparator(n);
                if (sep < 0) {
                    continue;
                }
                String lhs = n.substring(0, sep);
                if (lhs.endsWith("分别")) {
                    lhs = lhs.substring(0, lhs.length() - 2);
                }
                String rhs = n.substring(Math.min(n.length(), sep + sepLen(n, sep)));
                List<String> labelParts = splitLabels(lhs);
                if (labelParts.size() < 2) {
                    continue;
                }
                List<String> keys = new ArrayList<>();
                boolean allLabels = true;
                for (String part : labelParts) {
                    String flat = flatten(part);
                    String key = keyOfFlat.get(flat);
                    if (key == null) {
                        allLabels = false;
                        break;
                    }
                    keys.add(key);
                }
                if (!allLabels) {
                    continue;
                }
                int[] l = lines.get(i);
                mask(l[0], l[1]);
                List<String> values = splitValues(rhs);
                if (values.size() != labelParts.size()) {
                    notes.add("并列式数量不等（标签 " + labelParts.size() + " / 值 " + values.size()
                            + "），整组丢弃：" + line.trim());
                    continue;
                }
                List<Hit> pending = new ArrayList<>();
                List<String> bad = new ArrayList<>();
                for (int k = 0; k < keys.size(); k++) {
                    String key = keys.get(k);
                    String value = values.get(k);
                    if (hitKeys.contains(key)) {
                        bad.add("「" + labelParts.get(k) + "」重复出现");
                    } else if (!accept(value)) {
                        bad.add("「" + labelParts.get(k) + "」值不合格: " + value);
                    } else {
                        pending.add(new Hit(key, labelParts.get(k), value, line.trim(), "B"));
                    }
                }
                if (!bad.isEmpty()) {
                    notes.add("并列式整组丢弃（" + String.join("；", bad) + "）：" + line.trim());
                    continue;
                }
                for (Hit hit : pending) {
                    adopt(hit);
                }
            }
        }

        /** 找到并列式"标签组 → 值组"的分隔位置；不是并列式返回 -1 */
        private int findParallelSeparator(String n) {
            int idx = n.indexOf("分别");
            if (idx >= 0) {
                int after = idx + 2;
                int s = separatorAt(n, after);
                return s >= 0 ? after : -1;
            }
            // 没有"分别"：只有出现 2 个以上已知标签（用、或和连接）才算并列式
            int best = -1;
            for (int p = 0; p < n.length(); p++) {
                int s = separatorAt(n, p);
                if (s >= 0 && splitLabels(n.substring(0, p)).size() >= 2) {
                    best = p;
                    break;
                }
            }
            return best;
        }

        /** 位置 p 起是不是分隔符：是/为/:/= 返回其长度，否则 -1 */
        private int separatorAt(String n, int p) {
            if (p >= n.length()) {
                return -1;
            }
            char c = n.charAt(p);
            if (c == ':' || c == '=') {
                return 1;
            }
            if (c == '是' || c == '为') {
                return 1;
            }
            return -1;
        }

        private int sepLen(String n, int p) {
            int len = separatorAt(n, p);
            return len < 0 ? 0 : len;
        }

        private List<String> splitLabels(String lhs) {
            List<String> parts = new ArrayList<>();
            StringBuilder sb = new StringBuilder();
            for (char c : lhs.toCharArray()) {
                if (c == '、' || c == ',' || c == '和') {
                    addPart(parts, sb);
                } else {
                    sb.append(c);
                }
            }
            addPart(parts, sb);
            return parts;
        }

        private List<String> splitValues(String rhs) {
            List<String> parts = new ArrayList<>();
            StringBuilder sb = new StringBuilder();
            for (char c : rhs.toCharArray()) {
                if (c == '、' || c == ',' || c == ';') {
                    addPart(parts, sb);
                } else {
                    sb.append(c);
                }
            }
            addPart(parts, sb);
            return parts;
        }

        private void addPart(List<String> parts, StringBuilder sb) {
            String s = sb.toString().trim();
            sb.setLength(0);
            if (!s.isEmpty()) {
                parts.add(s);
            }
        }

        // ---------- 模式 C：换行式 ----------

        void runModeNextLine() {
            for (int i = 0; i < lines.size(); i++) {
                if (masked(i)) {
                    continue;
                }
                String line = lineRaw(i);
                String t = normalize(line).trim();
                if (t.isEmpty()) {
                    continue;
                }
                String key = keyOfFlat.get(flatten(t));
                if (key == null) {
                    continue;
                }
                int[] l = lines.get(i);
                mask(l[0], l[1]);
                if (i + 1 >= lines.size()) {
                    notes.add("标签「" + t + "」后面没有值，丢弃");
                    continue;
                }
                String next = lineRaw(i + 1);
                String nextTrim = normalize(next).trim();
                if (nextTrim.isEmpty()) {
                    notes.add("标签「" + t + "」下一行是空行，丢弃");
                    continue;
                }
                if (keyOfFlat.containsKey(flatten(nextTrim)) || startsWithLabel(nextTrim) != null) {
                    notes.add("标签「" + t + "」下一行还是标签，视为无值，丢弃");
                    continue;
                }
                int[] l2 = lines.get(i + 1);
                mask(l2[0], l2[1]);
                String value = next.trim();
                if (hitKeys.contains(key)) {
                    notes.add("标签「" + t + "」重复出现，只取第一次");
                    continue;
                }
                if (!accept(value)) {
                    notes.add("换行式的值不合格（「" + t + "」）：" + value);
                    continue;
                }
                adopt(new Hit(key, t, value, line.trim() + "\n" + next.trim(), "C"));
            }
        }

        // ---------- 模式 A：键值同段 ----------

        void runModeInline() {
            String text = new String(work);
            String n = normalize(text);
            int segStart = 0;
            int sepIdx = -1;
            Hit prev = null;
            String prevKey = null;
            int contLines = 0;
            int i = 0;
            while (i <= n.length()) {
                boolean end = i == n.length();
                char c = end ? 0 : n.charAt(i);
                if (end || isSep(c)) {
                    int segEnd = i;
                    String body = text.substring(segStart, segEnd);
                    String bodyNorm = normalize(body);
                    String lead = bodyNorm.trim();
                    if (lead.isEmpty()) {
                        prev = null;
                        prevKey = null;
                        contLines = 0;
                    } else {
                        int leadOffset = 0;
                        while (leadOffset < bodyNorm.length() && Character.isWhitespace(bodyNorm.charAt(leadOffset))) {
                            leadOffset++;
                        }
                        KnownLabel label = startsWithLabel(bodyNorm, leadOffset);
                        if (label != null) {
                            int labelEnd = labelEnd(bodyNorm, leadOffset, label);
                            String rest = bodyNorm.substring(Math.min(labelEnd, bodyNorm.length()));
                            int sep = inlineSeparator(rest);
                            if (sep < 0) {
                                notes.add("标签「" + label.text() + "」后没有分隔符，值不猜：" + bodyNorm.trim());
                                prev = null;
                                prevKey = null;
                                contLines = 0;
                            } else {
                                String value = body.substring(labelEnd + sep).trim();
                                if (value.isEmpty()) {
                                    notes.add("标签「" + label.text() + "」的值为空，丢弃：" + bodyNorm.trim());
                                    prev = null;
                                    prevKey = null;
                                    contLines = 0;
                                } else if (hitKeys.contains(label.key())) {
                                    notes.add("标签「" + label.text() + "」重复出现，只取第一次");
                                    prev = null;
                                    prevKey = null;
                                    contLines = 0;
                                } else if (!accept(value)) {
                                    notes.add("标签「" + label.text() + "」的值不合格：" + value);
                                    prev = null;
                                    prevKey = null;
                                    contLines = 0;
                                } else if (isSingleSpace(rest, sep) && containsAnyLabel(flatten(normalize(value)))) {
                                    // "备注 无 姓名 张三" 这类一行两对：单空格分隔且值里还有标签，宁可不取
                                    notes.add("标签「" + label.text() + "」用单个空格分隔，但值里还有另一个标签，不猜："
                                            + bodyNorm.trim());
                                    prev = null;
                                    prevKey = null;
                                    contLines = 0;
                                } else {
                                    Hit hit = new Hit(label.key(), label.text(), value,
                                            body.trim(), "A");
                                    adopt(hit);
                                    prev = hit;
                                    prevKey = label.key();
                                    contLines = 0;
                                }
                            }
                        } else if (prev != null && contLines < MAX_CONT_LINES) {
                            // 上一字段值的延续：用原分隔符拼回去（逗号/换行都保留）
                            String joined = prev.value() + rawSeparator(sepIdx) + body.trim();
                            if (accept(joined)) {
                                prev = new Hit(prev.key(), prev.label(), joined,
                                        prev.evidence() + rawSeparator(sepIdx) + body.trim(), prev.pattern());
                                hits.set(indexOfHit(prevKey), prev);
                                contLines++;
                            } else {
                                notes.add("延续后超过取值上限或夹杂标签，整条丢弃（「"
                                        + prev.label() + "」）：" + joined);
                                hits.remove(indexOfHit(prevKey));
                                hitKeys.remove(prevKey);
                                prev = null;
                                prevKey = null;
                                contLines = 0;
                            }
                        }
                    }
                    segStart = i + 1;
                    sepIdx = i;
                }
                i++;
            }
        }

        int indexOfHit(String key) {
            for (int k = hits.size() - 1; k >= 0; k--) {
                if (hits.get(k).key().equals(key)) {
                    return k;
                }
            }
            return -1;
        }

        String rawSeparator(int idx) {
            if (idx < 0 || idx >= raw.length()) {
                return "";
            }
            char c = raw.charAt(idx);
            return c == '\n' ? "\n" : String.valueOf(c);
        }

        // ---------- 公共判定 ----------

        void adopt(Hit hit) {
            hits.add(hit);
            hitKeys.add(hit.key());
        }

        /** 一条值能不能填：非空、不超长、不是标签、不夹带"标签+分隔符" */
        boolean accept(String value) {
            String v = value == null ? "" : value.trim();
            if (v.isEmpty() || v.length() > MAX_VALUE_LEN) {
                return false;
            }
            // 比较用归一化后的"压缩机"：全角冒号/逗号在这里也要认出来
            String flat = flatten(normalize(v));
            if (labelFlats.contains(flat)) {
                return false;
            }
            return !containsLabelWithSeparator(flat);
        }

        /** 标签后是"恰好一个空格"（不是冒号、不是 Tab、不是多空格） */
        static boolean isSingleSpace(String rest, int sep) {
            return sep == 1 && !rest.isEmpty() && rest.charAt(0) == ' ';
        }

        /** 值里有没有任何一个已知标签（用于"单空格分隔"时的防吞噬判断） */
        boolean containsAnyLabel(String flatValue) {
            for (String flat : labelFlats) {
                if (!flat.isEmpty() && flatValue.contains(flat)) {
                    return true;
                }
            }
            return false;
        }

        boolean containsLabelWithSeparator(String flatValue) {            for (String flat : labelFlats) {
                if (flat.isEmpty()) {
                    continue;
                }
                int from = 0;
                while (true) {
                    int at = flatValue.indexOf(flat, from);
                    if (at < 0) {
                        break;
                    }
                    int after = at + flat.length();
                    if (after < flatValue.length()) {
                        char c = flatValue.charAt(after);
                        if (c == ':' || c == '=' || c == '是' || c == '为') {
                            return true;
                        }
                    }
                    from = at + 1;
                }
            }
            return false;
        }

        /** 段首是不是已知标签（允许标签内部有空格）；是则返回它 */
        KnownLabel startsWithLabel(String bodyNorm) {
            return startsWithLabel(bodyNorm, 0);
        }

        KnownLabel startsWithLabel(String bodyNorm, int from) {
            for (KnownLabel l : labels) {
                if (labelEnd(bodyNorm, from, l) >= 0) {
                    return l;
                }
            }
            return null;
        }

        /** 标签在 from 处的结束位置（逐字比较、跳过文本里的空白）；不匹配返回 -1 */
        static int labelEnd(String text, int from, KnownLabel label) {
            int i = from;
            int j = 0;
            String lt = label.text();
            while (j < lt.length()) {
                char lc = lt.charAt(j);
                if (Character.isWhitespace(lc)) {
                    j++;
                    continue;
                }
                while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
                    i++;
                }
                if (i >= text.length() || text.charAt(i) != lc) {
                    return -1;
                }
                i++;
                j++;
            }
            return i;
        }

        /** 标签后紧跟的分隔符长度：":" "=" "是" "为" 各 1；连续空格/Tab 按整段空白算；没有返回 -1 */
        static int inlineSeparator(String rest) {
            if (rest.isEmpty()) {
                return -1;
            }
            char c = rest.charAt(0);
            if (c == ':' || c == '=' || c == '是' || c == '为') {
                return 1;
            }
            if (c == '\t') {
                return 1;
            }
            if (c == ' ') {
                int w = 0;
                while (w < rest.length() && rest.charAt(w) == ' ') {
                    w++;
                }
                // 一个空格也算分隔符（B36 修："教师姓名 李四"以前落到 AI，白花一次调用）；
                // 但值里若还夹着另一个标签，调用方会整条丢弃，不做"猜到哪里为止"。
                return w;
            }
            return -1;
        }
    }

    // ================= 工具 =================

    public static String normalize(String s) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) {
            switch (c[i]) {
                case '：' -> c[i] = ':';
                case '；' -> c[i] = ';';
                case '，' -> c[i] = ',';
                case '、' -> c[i] = ',';
                case '　' -> c[i] = ' ';
                default -> {
                }
            }
        }
        return new String(c);
    }

    /** 去掉所有空白：标签/值的比较都按"压缩机"口径，避免空格造成的假不相等 */
    public static String flatten(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (!Character.isWhitespace(c) && c != '　') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean isSep(char c) {
        return c == '\n' || c == ';' || c == ',' || c == '。';
    }

    private static List<KnownLabel> buildLabels(List<FieldSpec> specs) {
        Map<String, KnownLabel> byFlat = new LinkedHashMap<>();
        for (FieldSpec spec : specs) {
            if (spec.key() == null || spec.key().isBlank()) {
                continue;
            }
            List<String> texts = new ArrayList<>();
            if (spec.label() != null && !spec.label().isBlank()) {
                texts.add(spec.label().trim());
            }
            if (spec.aliases() != null) {
                for (String alias : spec.aliases()) {
                    if (alias != null && !alias.isBlank()) {
                        texts.add(alias.trim());
                    }
                }
            }
            for (String t : texts) {
                String flat = flatten(t);
                if (!flat.isEmpty()) {
                    byFlat.putIfAbsent(flat, new KnownLabel(spec.key(), t, flat));
                }
            }
        }
        List<KnownLabel> labels = new ArrayList<>(byFlat.values());
        labels.sort(Comparator.comparingInt((KnownLabel l) -> l.flat().length()).reversed());
        return labels;
    }
}
