package com.example.oa.system.service;

import com.example.oa.system.pojo.dto.DepartmentSaveDTO;
import com.example.oa.system.pojo.vo.DepartmentVO;

import java.util.List;

public interface DepartmentService {
    List<DepartmentVO> tree();
    List<DepartmentVO> disabledList();
    DepartmentVO getById(String id);
    void create(DepartmentSaveDTO dto);
    void update(String id, DepartmentSaveDTO dto);
    void disable(String id);
    void restore(String id);
    void delete(String id);

    /** 获取部门及所有子部门下的在职员工 userId 列表（供 business-service 通知推送使用） */
    List<String> getEmployeeUserIds(String departmentId);

    /** 获取当前员工所在部门及其所有子部门树（供通知发布页部门选择器） */
    List<DepartmentVO> myTree(String employeeId);

    /** 获取部门及所有子部门 ID 列表（含自身，供看板统计） */
    List<String> getSubDeptIds(String departmentId);
}
