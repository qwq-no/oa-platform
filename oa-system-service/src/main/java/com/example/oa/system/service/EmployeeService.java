package com.example.oa.system.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.system.pojo.dto.EmployeePageDTO;
import com.example.oa.system.pojo.dto.EmployeeSaveDTO;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.pojo.vo.RoleOptionVO;

import java.util.List;
import java.util.Map;

public interface EmployeeService {
    IPage<EmployeeVO> page(EmployeePageDTO dto, String currentEmployeeId);

    /** B117：员工列表角色筛选下拉，只返回启用角色（id/name） */
    List<RoleOptionVO> roleOptions();
    EmployeeVO getById(String id);
    Map<String, String> create(EmployeeSaveDTO dto);
    void update(String id, EmployeeSaveDTO dto);
    void delete(String id);
    long countActive();

    /** 获取某员工的所有下属（直接+间接，平铺列表） */
    List<EmployeeVO> getSubordinateTree(String superiorEmployeeId);

    /** 获取某员工的所有下属员工ID列表（用于 business-service 通知推送） */
    List<String> getSubordinateIds(String superiorEmployeeId);

    /** 获取直属下属员工ID列表（不递归，供请假审批） */
    List<String> getDirectSubordinateIds(String superiorEmployeeId);

    /** 根据部门ID列表查询在职员工的 employeeId 列表（供看板统计） */
    List<String> getEmployeeIdsByDepartments(List<String> deptIds);
}
