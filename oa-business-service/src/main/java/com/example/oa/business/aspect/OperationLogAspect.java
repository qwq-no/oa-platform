package com.example.oa.business.aspect;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.OaOperationLogMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.entity.OaOperationLog;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.OperationLogContext;
import lombok.extern.slf4j.Slf4j;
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
 * 业务操作日志 AOP — business-service 统一埋点。
 * <p>
 * Controller 去掉 Callable 后，AOP 在请求线程内执行，
 * {@link OperationLogContext} 可正确读到 X-User-Id / request attribute / IP。
 * 姓名尽力用 Feign 解析员工 real_name。
 */
@Slf4j
@Aspect
@Component
public class OperationLogAspect {

    private static final SpelExpressionParser SPEL = new SpelExpressionParser();
    private static final ParameterNameDiscoverer PARAM_DISCOVERER = new DefaultParameterNameDiscoverer();

    private final OaOperationLogMapper operationLogMapper;
    private final EmployeeFeignClient employeeFeignClient;

    public OperationLogAspect(OaOperationLogMapper operationLogMapper,
                              EmployeeFeignClient employeeFeignClient) {
        this.operationLogMapper = operationLogMapper;
        this.employeeFeignClient = employeeFeignClient;
    }

    @Around("@annotation(op)")
    public Object around(ProceedingJoinPoint jp, OperationLog op) throws Throwable {
        Object result = jp.proceed();
        try {
            EvaluationContext ctx = buildContext(jp, result);
            String detail = eval(op.detail(), ctx, null);
            String businessId = eval(op.businessId(), ctx, findFirstStringParam(jp));
            // 仍未取到业务id时，业务操作默认归属当前员工
            if (businessId == null || businessId.isBlank()) {
                businessId = OperationLogContext.currentEmployeeId();
            }
            write(op, businessId, detail);
        } catch (Exception e) {
            log.warn("写入操作日志失败: module={}, action={}, err={}", op.module(), op.action(), e.getMessage());
        }
        return result;
    }

    private void write(OperationLog op, String businessId, String detail) {
        String userId = OperationLogContext.currentUserId();
        if (userId == null || userId.isBlank()) return;

        OaOperationLog e = new OaOperationLog();
        e.setUserId(userId);
        e.setUserName(resolveUserName());
        e.setModule(op.module());
        e.setAction(op.action());
        e.setBusinessId(businessId);
        e.setDetail(detail);
        if (op.needIp()) e.setIp(OperationLogContext.currentIp());
        operationLogMapper.insert(e);
    }

    private String resolveUserName() {
        try {
            String employeeId = OperationLogContext.currentEmployeeId();
            if (employeeId == null || employeeId.isBlank()) return null;
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            if (r != null && r.getData() != null && r.getData().getRealName() != null) {
                return r.getData().getRealName();
            }
        } catch (Exception e) {
            log.debug("解析操作人姓名失败");
        }
        return null;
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
            // 其余视为普通文本
            return expr;
        } catch (Exception e) {
            return fallback != null ? fallback : expr;
        }
    }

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
