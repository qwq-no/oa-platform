package com.example.oa.business.semantic.service;

import com.example.oa.business.semantic.support.SemanticConflictException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时把 {@code resources/semantic/seed.json} 幂等写入库。
 * <p>
 * 两种失败刻意区别对待：
 * <ul>
 *   <li><b>规则冲突</b>（{@code D-23}）→ 打 ERROR 并抛出，宁可起不来也不带着互相矛盾的规则跑；</li>
 *   <li>其它异常（多半是迁移 28 还没跑、表不存在）→ 只 WARN 跳过，不阻断服务启动。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SemanticSeedLoader implements ApplicationRunner {

    private final SemanticRuleService ruleService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            SemanticRuleService.ImportResult result = ruleService.importSeed();
            log.info("语义层种子已载入：实体 {} / 关系 {} / 规则 {}（resources/semantic/seed.json）",
                    result.entities(), result.relations(), result.rules());
        } catch (SemanticConflictException e) {
            log.error("语义层种子导入失败：{}", e.getMessage());
            throw e;
        } catch (Exception e) {
            log.warn("语义层种子导入跳过（表可能尚未迁移）：{}", e.getMessage());
        }
    }
}
