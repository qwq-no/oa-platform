package com.example.oa.system.service;

/**
 * 操作日志写入服务 — 供 AOP 切面与手动埋点（如登录）共用。
 */
public interface OperationLogService {

    /**
     * 记录一条操作日志。
     *
     * @param module 模块
     * @param action 动作
     * @param detail 描述
     * @param needIp 是否记录来源IP（空 userId 时仍可记录，如登录）
     */
    void record(String module, String action, String detail, boolean needIp);

    /**
     * 记录一条操作日志（带业务对象ID）。
     */
    void record(String module, String action, String businessId, String detail, boolean needIp);

    /**
     * 显式指定操作人的记录（登录等场景，此时请求线程里还没有认证身份）。
     */
    void recordBy(String userId, String userName, String module, String action,
                  String businessId, String detail, String ip);
}
