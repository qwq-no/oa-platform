package com.example.oa.business.semantic.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.semantic.entity.SemanticEntity;
import com.example.oa.business.semantic.entity.SemanticRelation;
import com.example.oa.business.semantic.entity.SemanticRule;
import com.example.oa.business.semantic.mapper.SemanticEntityMapper;
import com.example.oa.business.semantic.mapper.SemanticRelationMapper;
import com.example.oa.business.semantic.mapper.SemanticRuleMapper;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.business.semantic.support.RuleEvaluator;
import com.example.oa.business.semantic.support.SemanticConflictException;
import com.example.oa.business.semantic.support.SemanticSeed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 规则的读取与种子导入。
 * <p>
 * 导入是<b>幂等 upsert</b>：改规则只改 {@code resources/semantic/seed.json}，重启即生效，不跑迁移。
 * 导入前先做冲突校验（{@code D-23}）：同 when、不同结论、又没声明 supersedes → 直接失败。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemanticRuleService {

    private static final String SEED_PATH = "semantic/seed.json";

    private final SemanticEntityMapper entityMapper;
    private final SemanticRelationMapper relationMapper;
    private final SemanticRuleMapper ruleMapper;

    public record ImportResult(int entities, int relations, int rules) {
    }

    public SemanticSeed readSeed() {
        try (InputStream in = new ClassPathResource(SEED_PATH).getInputStream()) {
            SemanticSeed seed = Json.mapper().readValue(in, SemanticSeed.class);
            if (seed == null) {
                throw new IllegalStateException(SEED_PATH + " 为空");
            }
            return seed;
        } catch (Exception e) {
            throw new IllegalStateException("读取种子失败: " + SEED_PATH, e);
        }
    }

    @Transactional
    public ImportResult importSeed() {
        return importSeed(readSeed());
    }

    @Transactional
    public ImportResult importSeed(SemanticSeed seed) {
        assertUnique(seed);

        List<SemanticRule> rules = new ArrayList<>();
        if (seed.getRules() != null) {
            for (SemanticSeed.RuleSeed r : seed.getRules()) {
                rules.add(toRule(r));
            }
        }
        RuleEvaluator.assertNoConflict(rules);

        int entities = 0;
        for (SemanticSeed.EntitySeed e : nullSafe(seed.getEntities())) {
            entities += entityMapper.upsert(e.getKey(), e.getTable(),
                    e.getPk() == null ? "id" : e.getPk(), e.getLabel(), e.getDescription(),
                    String.join(",", e.getColumns()), 1);
        }
        int relations = 0;
        for (SemanticSeed.RelationSeed r : nullSafe(seed.getRelations())) {
            relations += relationMapper.upsert(r.getKey(), r.getFrom(), r.getTo(), r.getKind(),
                    r.getFromCol(), r.getToCol(), r.getFragment(), r.getLabel(), r.getDescription(), 1);
        }
        int ruleCount = 0;
        for (SemanticRule rule : rules) {
            ruleCount += ruleMapper.upsert(rule.getRuleKey(), rule.getWhenJson(), rule.getThenJson(),
                    rule.getScope(), rule.getLabelZh(), rule.getSource(), rule.getKind(),
                    rule.getPriority(), rule.getEffectiveFrom(), rule.getEffectiveTo(),
                    rule.getSupersedes(), rule.getEnabled());
        }
        return new ImportResult(entities, relations, ruleCount);
    }

    public List<SemanticEntity> enabledEntities() {
        return entityMapper.selectList(new QueryWrapper<SemanticEntity>()
                .eq("enabled", 1).orderByAsc("id"));
    }

    public List<SemanticRelation> enabledRelations() {
        return relationMapper.selectList(new QueryWrapper<SemanticRelation>()
                .eq("enabled", 1).orderByAsc("id"));
    }

    public List<SemanticRule> enabledRules() {
        return ruleMapper.selectList(new QueryWrapper<SemanticRule>()
                .eq("enabled", 1).orderByAsc("rule_key"));
    }

    public List<RuleEvaluator.Conflict> conflicts() {
        return RuleEvaluator.conflicts(enabledRules());
    }

    private SemanticRule toRule(SemanticSeed.RuleSeed seed) {
        if (seed.getKey() == null || seed.getKey().isBlank()) {
            throw new IllegalStateException("规则缺 key");
        }
        SemanticRule rule = new SemanticRule();
        rule.setRuleKey(seed.getKey());
        rule.setWhenJson(Json.write(seed.getWhen()));
        rule.setThenJson(Json.write(seed.getThen()));
        rule.setScope(seed.getScope() == null ? "policy" : seed.getScope());
        rule.setLabelZh(seed.getLabel() == null ? seed.getKey() : seed.getLabel());
        rule.setSource(seed.getSource());
        rule.setKind(seed.getKind() == null ? "requirement" : seed.getKind());
        rule.setPriority(seed.getPriority() == null ? 100 : seed.getPriority());
        rule.setEffectiveFrom(parseDate(seed.getEffectiveFrom()));
        rule.setEffectiveTo(parseDate(seed.getEffectiveTo()));
        rule.setSupersedes(Json.write(seed.getSupersedes() == null ? List.of() : seed.getSupersedes()));
        rule.setEnabled(1);
        return rule;
    }

    private static LocalDate parseDate(String value) {
        return value == null || value.isBlank() ? null : LocalDate.parse(value);
    }

    private static void assertUnique(SemanticSeed seed) {
        Set<String> seen = new LinkedHashSet<>();
        for (SemanticSeed.EntitySeed e : nullSafe(seed.getEntities())) {
            if (!seen.add("entity:" + e.getKey())) {
                throw new SemanticConflictException("种子里有重复实体：" + e.getKey());
            }
        }
        seen.clear();
        for (SemanticSeed.RelationSeed r : nullSafe(seed.getRelations())) {
            if (!seen.add("relation:" + r.getKey())) {
                throw new SemanticConflictException("种子里有重复关系：" + r.getKey());
            }
        }
        seen.clear();
        for (SemanticSeed.RuleSeed r : nullSafe(seed.getRules())) {
            if (!seen.add("rule:" + r.getKey())) {
                throw new SemanticConflictException("种子里有重复规则：" + r.getKey());
            }
        }
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
