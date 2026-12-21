package com.example.oa.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.vo.EmployeeVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface EmployeeMapper extends BaseMapper<SysEmployee> {

    /**
     * 分页查询员工列表，关联部门名称
     */
    IPage<EmployeeVO> selectPageWithDept(Page<?> page,
                                         @Param("keyword") String keyword,
                                         @Param("departmentId") String departmentId,
                                         @Param("status") Integer status,
                                         @Param("roleId") String roleId,
                                         @Param("relationIds") List<String> relationIds);

    /**
     * 按 ID 查询员工，关联部门名称
     */
    EmployeeVO selectByIdWithDept(@Param("id") String id);

    /**
     * B94：按角色分页查关联员工（`sys_user_role` → `sys_employee.user_id`），关联部门名称
     */
    IPage<EmployeeVO> selectPageByRole(Page<?> page,
                                      @Param("roleId") String roleId,
                                      @Param("keyword") String keyword);
}
