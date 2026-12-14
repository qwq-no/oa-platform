package com.example.oa.system.pojo.dto;

import lombok.Data;

/**
 * B94：角色关联用户明细的查询参数。
 * <p>`pageSize` 缺省 200（角色页展开要一次看到全部），服务端上限 500。
 */
@Data
public class RoleUserPageDTO {
    private Integer page = 1;
    private Integer pageSize = 200;
    private String keyword;
}
