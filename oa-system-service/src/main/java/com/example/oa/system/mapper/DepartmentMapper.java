package com.example.oa.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.system.pojo.entity.SysDepartment;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DepartmentMapper extends BaseMapper<SysDepartment> {
}
