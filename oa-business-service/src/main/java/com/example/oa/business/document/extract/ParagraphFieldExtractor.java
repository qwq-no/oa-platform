package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.ParagraphLine;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 段落式表单抽取。
 * <p>
 * 处理没有表格、只有"标签：值"的正文，例如：
 * <pre>
 * 船名/航次：EVER GIVEN    S/O：SO-2024-001
 * 地址：上海市浦东新区……
 * </pre>
 * 一个段落里可以有多组标签值，用连续空格分隔。
 * <p>
 * 与表格抽取同样的精度原则：只认精确标签，取不到就返回空，不做模糊猜测。
 */
@Component
public class ParagraphFieldExtractor {

    /** 一段里按连续空格切成多个"标签：值" */
    private static final Pattern SEGMENT = Pattern.compile("\\s{2,}|_{3,}");
    /** 单个片段："标签：值"，标签不超过 24 字符 */
    private static final Pattern PAIR = Pattern.compile("^([^：:]{1,24})[：:]\\s*(.*)$");
    /** 值里的尾随下划线与空格 */
    private static final Pattern TRAILING = Pattern.compile("[\\s_＿]+$");

    /**
     * @return 命中的字段；位置用 {@code tableIndex = -1}、{@code row = 段落序号} 表示
     */
    public List<FieldHit> extract(List<ParagraphLine> paragraphs, List<FieldSpec> specs) {
        List<FieldHit> hits = new ArrayList<>();
        if (paragraphs == null || paragraphs.isEmpty()) {
            return hits;
        }
        Set<String> done = new LinkedHashSet<>();
        for (ParagraphLine line : paragraphs) {
            for (String segment : SEGMENT.split(line.getText())) {
                Matcher m = PAIR.matcher(segment.trim());
                if (!m.matches()) {
                    continue;
                }
                String rawLabel = m.group(1).trim();
                String value = TRAILING.matcher(m.group(2).trim()).replaceAll("").trim();
                if (rawLabel.isEmpty() || value.isEmpty()) {
                    continue;
                }
                // B39：与表格路径同一口径，抹掉空格/点号再比——段落里写成 "OceanVessel" 的
                // 标签同样要能对上字典里的 "Ocean Vessel"
                String label = DirectionResolver.compactLabel(rawLabel);
                for (FieldSpec spec : specs) {
                    if (done.contains(spec.getKey()) || !matches(spec, label)) {
                        continue;
                    }
                    FieldHit hit = new FieldHit();
                    hit.setFieldKey(spec.getKey());
                    hit.setQuote(value);
                    // -1 表示"来自段落"：前端据此显示"段落 N"而不是"表 N 行 M"
                    hit.setTableIndex(-1);
                    hit.setRow(line.getIndex());
                    hit.setCol(0);
                    hit.setSpan(1);
                    hit.setRowSpan(1);
                    hit.setConfidence(0.90);
                    hit.setMatchType(FieldHit.MatchType.LABEL_EXACT);
                    hits.add(hit);
                    done.add(spec.getKey());
                }
            }
        }
        return hits;
    }

    private boolean matches(FieldSpec spec, String label) {
        return spec.getLabels().stream()
                .map(DirectionResolver::compactLabel)
                .anyMatch(l -> !l.isEmpty() && l.equals(label));
    }
}
