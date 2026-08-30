package com.example.oa.common.annotation;

import java.lang.annotation.*;

/**
 * 业务操作日志注解 — 标记需要记录操作日志的方法（配合 AOP 切面使用）。
 * <p>
 * 用法示例（可在 Controller 或 Service 方法上）:
 * <pre>
 *   {@code @OperationLog(module = "employee", action = "create", needIp = true,
 *        detail = "#result.data.employeeId", businessId = "#result.data.employeeId")}
 * </pre>
 * detail / businessId 均支持 SpEL：#p0/#p1...（方法参数）、#result（返回值）。
 * businessId 一般取目标对象 id，如 @PathVariable id 的参数（写 #p0）或新增对象 id（写 #result...）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OperationLog {

    /** 模块：auth/employee/department/role/menu/attendance/leave/notification */
    String module();

    /** 动作：create/update/delete/disable/restore/assign/apply/approve/publish/login/logout... */
    String action();

    /** 是否需要记录来源 IP（登录与敏感操作建议 true） */
    boolean needIp() default false;

    /** 业务对象描述，支持 SpEL 表达式，如 "删除员工 {@code #p0}" */
    String detail() default "";

    /** 业务对象ID，支持 SpEL（#p0..#result），如 {@code #p0}（路径id）或 {@code #result.data.xxx}（新增id） */
    String businessId() default "";
}
