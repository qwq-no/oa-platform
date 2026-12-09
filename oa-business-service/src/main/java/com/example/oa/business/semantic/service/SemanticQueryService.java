package com.example.oa.business.semantic.service;

import com.example.oa.business.semantic.dto.SemanticQueryRequest;
import com.example.oa.business.semantic.entity.SemanticEntity;
import com.example.oa.business.semantic.entity.SemanticRelation;
import com.example.oa.business.semantic.entity.SemanticRule;
import com.example.oa.business.semantic.support.RuleEvaluator;
import com.example.oa.business.semantic.support.RuleText;
import com.example.oa.business.semantic.support.SemanticSqlBuilder;
import com.example.oa.business.semantic.vo.SemanticCatalogVO;
import com.example.oa.business.semantic.vo.SemanticConflictVO;
import com.example.oa.business.semantic.vo.SemanticQueryResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 语义层的两个只读能力：catalog（说明书）与 query（执行）。
 * <p>
 * query 的顺序：白名单校验 → 拼参数化 SQL → 取数（≤200 行）→ 用 context + 首行求规则 → 生成一句解释。
 * 规则求值不碰 SQL，SQL 也不碰规则，两条链路各自可单测。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemanticQueryService {

    /** explain 里用来指代一行的列（按优先级）。 */
    private static final List<String> DISPLAY_COLUMNS = List.of("real_name", "name", "code", "id");

    private final SemanticRuleService ruleService;
    private final JdbcTemplate jdbcTemplate;

    public SemanticCatalogVO catalog() {
        List<SemanticEntity> entities = ruleService.enabledEntities();
        List<SemanticRelation> relations = ruleService.enabledRelations();
        List<SemanticRule> rules = ruleService.enabledRules();

        SemanticCatalogVO vo = new SemanticCatalogVO();
        vo.setEntities(entities.stream().map(e -> {
            SemanticCatalogVO.EntityInfo info = new SemanticCatalogVO.EntityInfo();
            info.setKey(e.getEntityKey());
            info.setLabel(e.getLabelZh());
            info.setDescription(e.getDescription());
            info.setFields(SemanticSqlBuilder.splitColumns(e.getSearchableColumns()));
            return info;
        }).toList());
        vo.setRelations(relations.stream().map(r -> {
            SemanticCatalogVO.RelationInfo info = new SemanticCatalogVO.RelationInfo();
            info.setKey(r.getRelationKey());
            info.setFrom(r.getFromEntity());
            info.setTo(r.getToEntity());
            info.setLabel(r.getLabelZh());
            info.setKind(r.getKind());
            return info;
        }).toList());
        vo.setRules(rules.stream().map(r -> {
            SemanticCatalogVO.RuleInfo info = new SemanticCatalogVO.RuleInfo();
            info.setKey(r.getRuleKey());
            info.setLabel(r.getLabelZh());
            info.setWhenText(RuleText.whenText(jsonMap(r.getWhenJson())));
            info.setThenText(RuleText.thenText(jsonMap(r.getThenJson())));
            info.setKind(r.getKind());
            info.setScope(r.getScope());
            info.setSource(r.getSource());
            return info;
        }).toList());
        return vo;
    }

    public SemanticQueryResultVO query(SemanticQueryRequest request) {
        Map<String, SemanticEntity> entities = new LinkedHashMap<>();
        ruleService.enabledEntities().forEach(e -> entities.put(e.getEntityKey(), e));
        Map<String, SemanticRelation> relations = new LinkedHashMap<>();
        ruleService.enabledRelations().forEach(r -> relations.put(r.getRelationKey(), r));

        SemanticSqlBuilder.Built built = SemanticSqlBuilder.build(request, entities, relations);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(built.sql(), built.params().toArray());
        boolean truncated = rows.size() > SemanticSqlBuilder.MAX_ROWS;
        if (truncated) {
            rows = new ArrayList<>(rows.subList(0, SemanticSqlBuilder.MAX_ROWS));
        }

        Map<String, Object> vars = new LinkedHashMap<>();
        if (request.getContext() != null) {
            vars.putAll(request.getContext());
        }
        vars.putIfAbsent("today", LocalDate.now().toString());
        if (!rows.isEmpty()) {
            Map<String, Object> first = rows.get(0);
            for (SemanticSqlBuilder.Column column : built.columns()) {
                vars.putIfAbsent(column.field(), first.get(column.key()));
            }
        }

        RuleEvaluator.Evaluation evaluation =
                RuleEvaluator.evaluate(ruleService.enabledRules(), vars, LocalDate.now(),
                        request.getRuleCheck());

        SemanticQueryResultVO vo = new SemanticQueryResultVO();
        vo.setData(rows);
        vo.setPath(built.path());
        vo.setRules(evaluation.hits().stream().map(h -> {
            SemanticQueryResultVO.RuleHitVO hit = new SemanticQueryResultVO.RuleHitVO();
            hit.setKey(h.key());
            hit.setLabel(h.label());
            hit.setMatched(h.matched());
            hit.setConclusion(h.conclusion());
            hit.setSource(h.source());
            hit.setKind(h.kind());
            return hit;
        }).toList());
        vo.setSuppressed(evaluation.suppressed().stream().map(s -> {
            SemanticQueryResultVO.SuppressedVO suppressed = new SemanticQueryResultVO.SuppressedVO();
            suppressed.setKey(s.key());
            suppressed.setBy(s.by());
            suppressed.setReason(s.reason());
            return suppressed;
        }).toList());
        vo.setTruncated(truncated);
        vo.setExplain(explain(built, rows, evaluation));
        log.info("语义查询: entity={}, path={}, rows={}, matchedRules={}",
                request.getEntity(), built.path(), rows.size(),
                evaluation.hits().stream().filter(RuleEvaluator.Hit::matched).count());
        return vo;
    }

    public SemanticConflictVO conflicts() {
        List<RuleEvaluator.Conflict> conflicts = ruleService.conflicts();
        SemanticConflictVO vo = new SemanticConflictVO();
        vo.setConflicts(conflicts.stream().map(c -> {
            SemanticConflictVO.Pair pair = new SemanticConflictVO.Pair();
            pair.setKeyA(c.keyA());
            pair.setKeyB(c.keyB());
            pair.setWhenText(c.whenText());
            pair.setConclusionA(c.conclusionA());
            pair.setConclusionB(c.conclusionB());
            return pair;
        }).toList());
        return vo;
    }

    private String explain(SemanticSqlBuilder.Built built, List<Map<String, Object>> rows,
                           RuleEvaluator.Evaluation evaluation) {
        StringBuilder sb = new StringBuilder();
        if (rows.isEmpty()) {
            sb.append("未找到匹配数据");
        } else {
            Map<String, Object> row = rows.get(0);
            for (int hop = 0; hop <= built.path().size(); hop++) {
                String alias = "e" + hop;
                SemanticSqlBuilder.Column column = displayColumn(built, alias);
                if (hop > 0) {
                    sb.append(" → ");
                }
                if (column != null) {
                    Object value = row.get(column.key());
                    sb.append(value == null ? "（空）" : value);
                }
                if (hop > 0) {
                    sb.append("（").append(labelOf(built.path().get(hop - 1))).append("）");
                }
            }
        }
        if (evaluation.strictest() != null) {
            sb.append("；规则：").append(evaluation.strictest().conclusion());
            if (evaluation.strictest().source() != null) {
                sb.append("（").append(evaluation.strictest().source()).append("）");
            }
        } else {
            evaluation.hits().stream().filter(RuleEvaluator.Hit::matched).findFirst().ifPresent(hit -> {
                sb.append("；规则：").append(hit.conclusion());
                if (hit.source() != null) {
                    sb.append("（").append(hit.source()).append("）");
                }
            });
        }
        if (evaluation.strictestNote() != null) {
            sb.append("；").append(evaluation.strictestNote());
        }
        return sb.toString();
    }

    private SemanticSqlBuilder.Column displayColumn(SemanticSqlBuilder.Built built, String alias) {
        for (String name : DISPLAY_COLUMNS) {
            for (SemanticSqlBuilder.Column column : built.columns()) {
                if (column.alias().equals(alias) && column.column().equals(name)) {
                    return column;
                }
            }
        }
        return built.columns().stream().filter(c -> c.alias().equals(alias)).findFirst().orElse(null);
    }

    private static String labelOf(String pathStep) {
        int open = pathStep.indexOf('（');
        int close = pathStep.lastIndexOf('）');
        return open >= 0 && close > open ? pathStep.substring(open + 1, close) : pathStep;
    }

    private static Map<String, Object> jsonMap(String json) {
        Map<String, Object> map = com.example.oa.business.semantic.support.Json.read(json, Map.class);
        return map == null ? Map.of() : map;
    }
}
