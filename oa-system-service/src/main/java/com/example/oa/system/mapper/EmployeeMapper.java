package com.example.oa.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.vo.EmployeeVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface EmployeeMapper extends BaseMapper<SysEmployee> {

    /**
     * 分页查询员工列表，关联部门名称
     */
    IPage<EmployeeVO> selectPageWithDept(Page<?> page,
                                         @Param("keyword") String keyword,
                                         @Param("departmentId") String departmentId,
                                         @Param("status") Integer status);

    /**
     * 按 ID 查询员工，关联部门名称
     */
    EmployeeVO selectByIdWithDept(@Param("id") String id);
}
