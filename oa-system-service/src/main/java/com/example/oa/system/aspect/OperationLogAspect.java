package com.example.oa.system.aspect;

import com.example.oa.common.annotation.OperationLog;
import com.example.oa.system.service.OperationLogService;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

/**
 * 业务操作日志 AOP — 统一埋点。
 * <p>
 * 在标了 {@code @OperationLog} 的方法上记录"谁/何时/做了什么"。
 * 业务改为同步执行后，AOP 在请求线程内运行，可正确读取请求上下文（userId/IP）。
 * detail / businessId 均支持 SpEL（{#p0}..#result）：
 *   - detail 通常用于人读摘要，如 "删除员工 #{p0}"
 *   - businessId 通常取目标 id，如路径 id #{p0}，或新增对象 id #{result.data.xxx}
 */
@Aspect
@Component
public class OperationLogAspect {

    private static final SpelExpressionParser SPEL = new SpelExpressionParser();
    private static final ParameterNameDiscoverer PARAM_DISCOVERER = new DefaultParameterNameDiscoverer();

    private final OperationLogService operationLogService;

    public OperationLogAspect(OperationLogService operationLogService) {
        this.operationLogService = operationLogService;
    }

    @Around("@annotation(op)")
    public Object around(ProceedingJoinPoint jp, OperationLog op) throws Throwable {
        Object result = jp.proceed();
        try {
            EvaluationContext ctx = buildContext(jp, result);
            String detail = eval(op.detail(), ctx, null);
            String businessId = eval(op.businessId(), ctx, findFirstStringParam(jp));
            operationLogService.record(op.module(), op.action(), businessId, detail, op.needIp());
        } catch (Exception e) {
            // 日志失败绝不影响业务
        }
        return result;
    }

    private EvaluationContext buildContext(ProceedingJoinPoint jp, Object result) {
        EvaluationContext ctx = new StandardEvaluationContext();
        Object[] args = jp.getArgs();
        String[] paramNames = PARAM_DISCOVERER.getParameterNames(((MethodSignature) jp.getSignature()).getMethod());
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                ctx.setVariable("p" + i, args[i]);
                if (paramNames != null && i < paramNames.length) {
                    ctx.setVariable(paramNames[i], args[i]);
                }
            }
        }
        ctx.setVariable("result", result);
        return ctx;
    }

    /**
     * 解析 SpEL 表达式。
     * <p>自动兼容两种写法：
     * <ul>
     *   <li>普通表达式（不含 <code>#{</code>）：如 <code>#p0</code>、<code>#result.data.employeeId</code></li>
     *   <li>模板表达式（含 <code>#{...}</code>）：如 <code>新增员工 #{p0.realName}</code> —— 内嵌替换，其余为文本</li>
     * </ul>
     */
    private String eval(String expr, EvaluationContext ctx, String fallback) {
        if (expr == null || expr.isBlank()) return fallback;
        try {
            // 含模板标记 #{...} → 仅 #{...} 片段求值，其余为文本
            if (expr.contains("#{")) {
                Object value = SPEL.parseExpression(
                        expr, new org.springframework.expression.common.TemplateParserContext()).getValue(ctx);
                return value != null ? String.valueOf(value) : fallback;
            }
            // 以 # 开头的纯表达式（#p0 / #result.xxx）→ 普通求值
            if (expr.trim().startsWith("#")) {
                Object v = SPEL.parseExpression(expr).getValue(ctx);
                return v != null ? String.valueOf(v) : fallback;
            }
            // 其余视为普通文本（如 "修改个人信息"），直接返回
            return expr;
        } catch (Exception e) {
            return fallback != null ? fallback : expr;
        }
    }

    /** 兜底：当 businessId 未配置 SpEL 时，取第一个非空 String 参数（如 @PathVariable id）。 */
    private String findFirstStringParam(ProceedingJoinPoint jp) {
        Object[] args = jp.getArgs();
        if (args != null) {
            for (Object a : args) {
                if (a instanceof String s && !s.isBlank()) {
                    return s.length() > 100 ? s.substring(0, 100) : s;
                }
            }
        }
        return null;
    }
}
