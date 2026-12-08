package com.example.oa.business.kb.support;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 语料切分（纯函数，无 IO、无 Spring）。
 *
 * <p><b>规则</b>（对应任务书 47 第四节，与本类单测一一对应）：
 * <ol>
 *   <li>以 {@code ##} / {@code ###} 为边界；H1 只是文档标题，不算边界也不算正文
 *       （标题已经进了 {@code heading_path}）；{@code ####} 及更深一律当正文。</li>
 *   <li>同一 {@code ##} 组内，正文合计不足 {@value #MERGE_BELOW} 字 → 整组合成一块；
 *       否则相邻节点里「短节点 + 下一个节点」不超过 {@value #SPLIT_ABOVE} 字就并成一块
 *       （短节并入同父节）。合并后沿用**前一个**节点的章节路径。</li>
 *   <li>单块超过 {@value #SPLIT_ABOVE} 字 → 按自然段再切，overlap = 上一块最后一句。</li>
 *   <li>代码块（```）与表格行（{@code |}）是原子块，永不切开；因此允许该块超长。</li>
 *   <li>纯标题块、纯分隔线（{@code ---}）块、空白块丢弃。</li>
 *   <li>幂等：同一份 md 连续切两次，块数、{@code heading_path}、{@code content} 完全一致。</li>
 * </ol>
 *
 * <p>{@code heading_path} 的拼法是「文档标题 + 各级标题」，每级前面加 {@code §}：
 * {@code 差旅费管理办法 §3 住宿标准}、{@code 差旅费管理办法 §4 交通标准 §4.1 城际交通}。
 * 这样评测集里只写了各级标题（如 {@code 4.1 城际交通}）也能按后缀映射到块。
 */
public final class MarkdownChunker {

    /** 正文不足这个字数就与同父节合并。 */
    public static final int MERGE_BELOW = 200;
    /** 单块超过这个字数就按自然段再切。 */
    public static final int SPLIT_ABOVE = 500;

    private static final Pattern H1 = Pattern.compile("^#\\s+.*$");
    private static final Pattern H2 = Pattern.compile("^##\\s+(.+)$");
    private static final Pattern H3 = Pattern.compile("^###\\s+(.+)$");
    private static final Pattern ANY_HEADING = Pattern.compile("^#{1,6}\\s+.*$");
    private static final Pattern SEPARATOR = Pattern.compile("^\\s*([-*_])\\1{2,}\\s*$");
    private static final String SENTENCE_ENDS = "。！？；!?;";
    private static final String FENCE = "```";

    private MarkdownChunker() {
    }

    /** 一个待落库的切分块。 */
    public record Draft(String headingPath, String content) {
    }

    /**
     * @param docTitle 文档标题（已解析，非空）
     * @param body     去掉 front-matter 之后的正文
     */
    public static List<Draft> chunk(String docTitle, String body) {
        List<String> lines = List.of(body.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1));

        List<Integer> h2At = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (H2.matcher(lines.get(i)).matches()) {
                h2At.add(i);
            }
        }

        List<Draft> drafts = new ArrayList<>();

        // ---- ① 第一个 ## 之前的内容（preamble）：路径就是文档标题 ----
        int beforeFirstH2 = h2At.isEmpty() ? lines.size() : h2At.get(0);
        String preamble = slice(lines, 0, beforeFirstH2);
        if (meaningful(preamble)) {
            drafts.addAll(toDrafts(docTitle, preamble));
        }

        // ---- ② 每个 ## 组：先拆成节点，再按字数合并 ----
        for (int g = 0; g < h2At.size(); g++) {
            int start = h2At.get(g);
            int end = (g + 1 < h2At.size()) ? h2At.get(g + 1) : lines.size();
            String h2Path = docTitle + " §" + H2.matcher(lines.get(start)).replaceFirst("$1").strip();

            List<Integer> h3At = new ArrayList<>();
            for (int i = start + 1; i < end; i++) {
                if (H3.matcher(lines.get(i)).matches()) {
                    h3At.add(i);
                }
            }

            List<Node> group = new ArrayList<>();
            if (h3At.isEmpty()) {
                group.add(new Node(h2Path, slice(lines, start, end)));
            } else {
                group.add(new Node(h2Path, slice(lines, start, h3At.get(0))));
                for (int k = 0; k < h3At.size(); k++) {
                    int s = h3At.get(k);
                    int e = (k + 1 < h3At.size()) ? h3At.get(k + 1) : end;
                    String h3Path = h2Path + " §" + H3.matcher(lines.get(s)).replaceFirst("$1").strip();
                    group.add(new Node(h3Path, slice(lines, s, e)));
                }
            }

            int total = 0;
            for (Node n : group) {
                total += n.len();
            }

            List<Node> merged = new ArrayList<>();
            if (total < MERGE_BELOW) {
                merged.add(new Node(h2Path, slice(lines, start, end)));
            } else {
                for (Node n : group) {
                    if (!merged.isEmpty()) {
                        Node last = merged.get(merged.size() - 1);
                        if (last.len() < MERGE_BELOW && last.len() + n.len() <= SPLIT_ABOVE) {
                            merged.set(merged.size() - 1,
                                    new Node(last.path(), last.text() + "\n" + n.text()));
                            continue;
                        }
                    }
                    merged.add(n);
                }
            }

            for (Node n : merged) {
                if (meaningful(n.text())) {
                    drafts.addAll(toDrafts(n.path(), n.text()));
                }
            }
        }
        return drafts;
    }

    // ---------------- 内部 ----------------

    private record Node(String path, String text) {
        int len() {
            return MarkdownChunker.len(text);
        }
    }

    /** 取 [start, end) 行，丢掉 H1 行（标题不进正文）。 */
    private static String slice(List<String> lines, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < end; i++) {
            String line = lines.get(i);
            if (H1.matcher(line).matches()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString().strip();
    }

    private static List<Draft> toDrafts(String path, String text) {
        String trimmed = text.strip();
        if (len(trimmed) <= SPLIT_ABOVE) {
            return List.of(new Draft(path, trimmed));
        }
        List<Draft> out = new ArrayList<>();
        for (String part : splitLong(trimmed)) {
            out.add(new Draft(path, part));
        }
        return out;
    }

    /**
     * 超长块按自然段切：代码块与表格行是原子块，单个块再长也不切；
     * 新块以「上一块最后一句」开头做 overlap。
     */
    static List<String> splitLong(String text) {
        List<String> blocks = blocks(text);
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String block : blocks) {
            if (cur.length() == 0) {
                cur.append(block);
            } else if (len(cur.toString()) + len(block) + 2 <= SPLIT_ABOVE) {
                cur.append("\n\n").append(block);
            } else {
                String done = cur.toString().strip();
                parts.add(done);
                String overlap = lastSentence(done);
                cur.setLength(0);
                if (!overlap.isEmpty()) {
                    cur.append(overlap).append("\n\n");
                }
                cur.append(block);
            }
        }
        if (cur.length() > 0) {
            parts.add(cur.toString().strip());
        }
        return parts;
    }

    /** 按空行切自然段；``` 围栏内的空行不切，因此代码块整段保留。 */
    private static List<String> blocks(String text) {
        List<String> blocks = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inCode = false;
        for (String line : text.split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.startsWith(FENCE)) {
                inCode = !inCode;
                appendLine(cur, line);
                continue;
            }
            if (!inCode && trimmed.isEmpty()) {
                if (cur.length() > 0) {
                    blocks.add(cur.toString().strip());
                    cur.setLength(0);
                }
                continue;
            }
            appendLine(cur, line);
        }
        if (cur.length() > 0) {
            blocks.add(cur.toString().strip());
        }
        return blocks;
    }

    private static void appendLine(StringBuilder sb, String line) {
        if (sb.length() > 0) {
            sb.append('\n');
        }
        sb.append(line);
    }

    /** 最后一句：从倒数第二个句末标点之后到最后一个句末标点（含）。找不到就返回空串。 */
    static String lastSentence(String text) {
        int last = -1;
        for (int i = text.length() - 1; i >= 0; i--) {
            if (SENTENCE_ENDS.indexOf(text.charAt(i)) >= 0) {
                last = i;
                break;
            }
        }
        if (last < 0) {
            return "";
        }
        int prev = -1;
        for (int i = last - 1; i >= 0; i--) {
            if (SENTENCE_ENDS.indexOf(text.charAt(i)) >= 0) {
                prev = i;
                break;
            }
        }
        String sentence = text.substring(prev + 1, last + 1).strip();
        // 一句话就超过 120 字时只留末尾 120 字，overlap 不该喧宾夺主
        return sentence.length() > 120 ? sentence.substring(sentence.length() - 120) : sentence;
    }

    /** 去掉标题行、分隔线、空白后还有内容才算有效块。 */
    private static boolean meaningful(String text) {
        for (String line : text.split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || ANY_HEADING.matcher(trimmed).matches()
                    || SEPARATOR.matcher(trimmed).matches()) {
                continue;
            }
            return true;
        }
        return false;
    }

    private static int len(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                n++;
            }
        }
        return n;
    }
}
