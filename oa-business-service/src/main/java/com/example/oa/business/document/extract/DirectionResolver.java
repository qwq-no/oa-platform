package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.extract.model.TableDirection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * 每张表单独判定取值方向。
 * <p>
 * 判据不是"看起来像什么"，而是"哪边取得到值"：对每个标签格，看它右侧同行、
 * 下方同列是否还能取到值，两个计数谁大听谁的。平局时用表宽和首列标签占比兜底。
 * 同一份文档里不同表可以方向不同，所以结果按表存放。
 */
@Slf4j
@Component
public class DirectionResolver {

    /** 首列标签占比达到该值判为横向 */
    private static final double LABEL_RATIO_THRESHOLD = 0.6;
    /** 中文标签文本长度上限（超过多半是值不是标签） */
    private static final int LABEL_MAX_LENGTH_CJK = 12;
    /** 拉丁文标签长度上限：英文标签常是 2~4 个单词，比中文长 */
    private static final int LABEL_MAX_LENGTH_LATIN = 24;

    public void resolveAll(List<GridTable> tables, Set<String> knownLabels) {
        for (GridTable table : tables) {
            table.setDirection(resolve(table, knownLabels));
            int[] score = score(table, knownLabels);
            log.debug("表{} 方向={} 横向命中={} 纵向命中={} 尺寸={}x{}",
                    table.getIndex(), table.getDirection(), score[0], score[1],
                    table.getRowCount(), table.getColCount());
        }
    }

    public TableDirection resolve(GridTable table, Set<String> knownLabels) {
        int[] score = score(table, knownLabels);
        if (score[0] > score[1]) {
            return TableDirection.HORIZONTAL;
        }
        if (score[1] > score[0]) {
            return TableDirection.VERTICAL;
        }
        // 平局：窄表按横向；否则看首列是不是基本全是标签
        if (table.getColCount() <= 2) {
            return TableDirection.HORIZONTAL;
        }
        double ratio = labelRatioInFirstColumn(table, knownLabels);
        return ratio >= LABEL_RATIO_THRESHOLD ? TableDirection.HORIZONTAL : TableDirection.VERTICAL;
    }

    /** @return [横向可取值数, 纵向可取值数] */
    public int[] score(GridTable table, Set<String> knownLabels) {
        int horizontal = 0;
        int vertical = 0;
        for (GridCell cell : table.getCells()) {
            if (!isLabelLike(cell, knownLabels)) {
                continue;
            }
            // 邻居本身像标签时不算"取到值"：
            // 两列标签-值表里，标签的下方是另一个标签，若计入会让纵向得分虚高
            GridCell right = table.rightNeighbor(cell);
            if (right != null && right.getCol() >= cell.endCol() && !isLabelLike(right, knownLabels)) {
                horizontal++;
            }
            GridCell down = table.downNeighbor(cell);
            if (down != null && !isLabelLike(down, knownLabels)) {
                vertical++;
            }
        }
        return new int[]{horizontal, vertical};
    }

    boolean isLabelLike(GridCell cell, Set<String> knownLabels) {
        if (!cell.hasText()) {
            return false;
        }
        String label = normalizeLabel(cell.getText());
        if (knownLabels != null && knownLabels.contains(label)) {
            return true;
        }
        if (label.isEmpty() || label.length() > maxLabelLength(label)) {
            return false;
        }
        // 含数字、明显是值或句子的，不算标签
        if (label.matches(".*\\d.*")) {
            return false;
        }
        return !label.matches(".*[。；;，,].*");
    }

    /** 含汉字的标签按字数放宽，纯拉丁文本按字符数放宽——同一份中英混排文档也能用同一套判据 */
    private int maxLabelLength(String label) {
        boolean hasHan = label.codePoints()
                .anyMatch(cp -> Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN);
        return hasHan ? LABEL_MAX_LENGTH_CJK : LABEL_MAX_LENGTH_LATIN;
    }

    private double labelRatioInFirstColumn(GridTable table, Set<String> knownLabels) {        List<GridCell> firstCol = table.cellsInCol(0);
        if (firstCol.isEmpty()) {
            return 0;
        }
        long labels = firstCol.stream().filter(c -> isLabelLike(c, knownLabels)).count();
        return (double) labels / firstCol.size();
    }

    /**
     * 用于"标签 ↔ docx 单元格文字"的宽松比对：
     * 先按 {@link #normalizeLabel} 处理，再抹掉空白与常见分隔符。
     * <p>
     * 因为 PDF 抽出来的标签经常丢空格（{@code Ocean Vessel} → {@code OceanVessel}），
     * 而 docx 单元格里是带空格的原文，直接 contains 永远匹配不上。
     */
    public static String compactLabel(String text) {
        return normalizeLabel(text).replaceAll("[\\s\\-_.·:：/\\\\()（）\\[\\]【】,，]", "");
    }

    public static String normalizeLabel(String text) {        if (text == null) {
            return "";
        }
        String s = text.replace("\u00A0", " ");
        // 英文标签常带中文注解，且可能叠两层：Port of Discharge (POD) (卸货港)
        // 注解不参与长度判断，也不参与匹配——循环剥到没有为止
        String stripped;
        do {
            stripped = s;
            s = s.replaceAll("[（(][^（）()]{1,20}[)）]\\s*$", "");
        } while (!s.equals(stripped));
        return s.replaceAll("^[*\\s]+", "")
                .replaceAll("[\\s:：]+$", "")
                .trim()
                // 单证里大小写混用极常见（SHIPPER / Shipper / shipper），统一小写后再比对
                .toLowerCase(java.util.Locale.ROOT);
    }
    /**
     * 字段键统一小写：单证里 SHIPPER / Shipper / shipper 混用极常见，
     * 键名如果保留大小写，字典里就会出现 pol 和 POL 两条互不相认的数据。
     */
    public static String normalizeKey(String key) {
        return key == null ? "" : key.replace("\u00A0", " ").trim().toLowerCase(java.util.Locale.ROOT);
    }
}
