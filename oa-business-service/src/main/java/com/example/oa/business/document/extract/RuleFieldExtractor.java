package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.extract.model.TableDirection;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * 规则抽取（下位方案）。
 * <p>
 * 不调用任何模型：靠标签别名定位字段，按表方向取相邻单元格的值，取不到再用可选正则兜底。
 * <p>
 * <b>精度优先</b>：只认精确标签，不做"包含匹配"。理由是同义词永远补不全，
 * 而模糊匹配会把 "Port of Loading" 错配给字段 port —— 错值比空值危险得多。
 * 语义等价的判断（如 To the Order of ≈ Consignee）交给模型层，规则层宁可返回 UNRECOGNIZED。
 */
@Component
public class RuleFieldExtractor {

    public List<FieldHit> extract(List<GridTable> tables, List<FieldSpec> specs) {
        Set<String> knownLabels = new LinkedHashSet<>();
        for (FieldSpec spec : specs) {
            for (String label : spec.getLabels()) {
                knownLabels.add(DirectionResolver.normalizeLabel(label));
            }
        }

        List<FieldHit> hits = new ArrayList<>();
        for (FieldSpec spec : specs) {
            FieldHit hit = extractOne(tables, spec, knownLabels);
            if (hit != null) {
                hits.add(hit);
            }
        }
        return hits;
    }

    private FieldHit extractOne(List<GridTable> tables, FieldSpec spec, Set<String> knownLabels) {
        // 1) 精确标签匹配
        for (GridTable table : tables) {
            for (GridCell cell : table.getCells()) {
                if (!cell.hasText() || !matchesExactly(cell, spec)) {
                    continue;
                }
                GridCell value = resolveValue(table, cell, spec, knownLabels);
                if (value != null) {
                    FieldHit hit = FieldHit.of(spec.getKey(), value, 0.95, FieldHit.MatchType.LABEL_EXACT);
                    hit.setTableIndex(table.getIndex());
                    return hit;
                }
            }
        }

        // 2) 正则兜底
        if (spec.getRegex() != null) {
            for (GridTable table : tables) {
                for (GridCell cell : table.getCells()) {
                    if (!cell.hasText()) {
                        continue;
                    }
                    Matcher m = spec.getRegex().matcher(cell.getText());
                    if (m.find()) {
                        String quote = m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group();
                        FieldHit hit = FieldHit.of(spec.getKey(), cell, 0.60, FieldHit.MatchType.REGEX);
                        hit.setQuote(quote);
                        hit.setTableIndex(table.getIndex());
                        return hit;
                    }
                }
            }
        }
        return null;
    }

    private GridCell resolveValue(GridTable table, GridCell labelCell, FieldSpec spec, Set<String> knownLabels) {
        TableDirection direction = table.getDirection() == null
                ? TableDirection.HORIZONTAL : table.getDirection();

        if (direction == TableDirection.HORIZONTAL) {
            for (GridCell candidate : table.cellsInRow(labelCell.getRow())) {
                if (candidate.getCol() < labelCell.endCol() || !candidate.hasText()) {
                    continue;
                }
                if (isAnotherLabel(candidate, spec, knownLabels)) {
                    continue;
                }
                return candidate;
            }
            return null;
        }

        int startRow = labelCell.getRow() + labelCell.getRowSpan();
        for (GridCell candidate : table.cellsInCol(labelCell.getCol())) {
            if (candidate.getRow() < startRow || !candidate.hasText()) {
                continue;
            }
            if (isAnotherLabel(candidate, spec, knownLabels)) {
                continue;
            }
            return candidate;
        }
        return null;
    }

    /** 候选是"别的字段的标签"时跳过，避免把下一个字段名当成值 */
    private boolean isAnotherLabel(GridCell candidate, FieldSpec spec, Set<String> knownLabels) {
        String text = DirectionResolver.normalizeLabel(candidate.getText());
        if (!knownLabels.contains(text)) {
            return false;
        }
        return !spec.getLabels().stream()
                .map(DirectionResolver::normalizeLabel)
                .anyMatch(text::equals);
    }

    private boolean matchesExactly(GridCell cell, FieldSpec spec) {
        String text = DirectionResolver.normalizeLabel(cell.getText());
        return spec.getLabels().stream()
                .map(DirectionResolver::normalizeLabel)
                .anyMatch(text::equals);
    }
}
