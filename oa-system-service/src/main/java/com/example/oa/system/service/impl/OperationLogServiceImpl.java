package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.system.pojo.entity.OaOperationLog;
import com.example.oa.common.utils.OperationLogContext;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.OaOperationLogMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.entity.SysUser;
import com.example.oa.system.service.OperationLogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 操作日志写入实现。
 * <p>
 * 日志写入失败只 warn、绝不影响业务。用户名冗余落地，避免查询时逐条联查。
 */
@Slf4j
@Service
public class OperationLogServiceImpl implements OperationLogService {

    private final OaOperationLogMapper operationLogMapper;
    private final UserMapper userMapper;
    private final EmployeeMapper employeeMapper;

    public OperationLogServiceImpl(OaOperationLogMapper operationLogMapper,
                                   UserMapper userMapper, EmployeeMapper employeeMapper) {
        this.operationLogMapper = operationLogMapper;
        this.userMapper = userMapper;
        this.employeeMapper = employeeMapper;
    }

    @Override
    public void record(String module, String action, String detail, boolean needIp) {
        record(module, action, null, detail, needIp);
    }

    @Override
    public void record(String module, String action, String businessId, String detail, boolean needIp) {
        try {
            String userId = OperationLogContext.currentUserId();
            OaOperationLog e = new OaOperationLog();
            e.setUserId(userId);
            if (userId != null && !userId.isBlank()) {
                e.setUserName(resolveUserName(userId));
            }
            e.setModule(module);
            e.setAction(action);
            e.setBusinessId(businessId);
            e.setDetail(detail);
            if (needIp) e.setIp(OperationLogContext.currentIp());
            operationLogMapper.insert(e);
        } catch (Exception ex) {
            log.warn("写入操作日志失败: module={}, action={}, err={}", module, action, ex.getMessage());
        }
    }

    @Override
    public void recordBy(String userId, String userName, String module, String action,
                         String businessId, String detail, String ip) {
        try {
            OaOperationLog e = new OaOperationLog();
            e.setUserId(userId);
            // 未传入姓名时，若给了 userId 则自动解析一次
            e.setUserName((userName == null || userName.isBlank())
                    ? resolveUserName(userId) : userName);
            e.setModule(module);
            e.setAction(action);
            e.setBusinessId(businessId);
            e.setDetail(detail);
            e.setIp(ip);
            operationLogMapper.insert(e);
        } catch (Exception ex) {
            log.warn("写入操作日志失败: module={}, action={}, err={}", module, action, ex.getMessage());
        }
    }

    private String resolveUserName(String userId) {
        try {
            SysUser u = userMapper.selectById(userId);
            if (u == null) return null;
            SysEmployee emp = employeeMapper.selectOne(
                    new QueryWrapper<SysEmployee>().eq("user_id", userId).last("LIMIT 1"));
            if (emp != null && emp.getRealName() != null && !emp.getRealName().isBlank()) {
                return emp.getRealName();
            }
            return u.getUsername();
        } catch (Exception e) {
            log.debug("解析操作人姓名失败 userId={}", userId);
            return null;
        }
    }
}
