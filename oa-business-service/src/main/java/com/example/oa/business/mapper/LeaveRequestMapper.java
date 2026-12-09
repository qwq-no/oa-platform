package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.LeaveRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface LeaveRequestMapper extends BaseMapper<LeaveRequest> {

    /**
     * 审批迁移：带 from 条件，保证并发下同一张单只被批一次（B61 状态机出口之一）。
     *
     * @return 1=迁移成功，0=状态已变（调用方报"该申请已处理"并回滚事务）
     */
    @Update("UPDATE leave_request SET status = #{to}, approver_id = #{approverId}, approve_time = NOW(), "
            + "approve_comment = #{comment}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transitionApproval(@Param("id") String id,
                           @Param("from") String from,
                           @Param("to") String to,
                           @Param("approverId") String approverId,
                           @Param("comment") String comment);

    /**
     * 撤回/撤销迁移：带 from 条件，防止与审批并发时双写。
     *
     * @return 1=迁移成功，0=状态已变
     */
    @Update("UPDATE leave_request SET status = 'cancelled', updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transitionCancel(@Param("id") String id, @Param("from") String from);
}
